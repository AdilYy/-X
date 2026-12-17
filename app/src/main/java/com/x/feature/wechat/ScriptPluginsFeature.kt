package com.x.feature.wechat

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.x.config.XConfig
import com.x.core.XLog
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec
import com.x.host.SelfAccount
import io.github.libxposed.api.XposedInterface
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context as JsContext
import org.mozilla.javascript.ContextAction
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Function
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Script
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import java.lang.reflect.Constructor
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

private const val SCRIPT_TAG = "X/ScriptPlugin"

/** 本地 JavaScript 脚本插件运行时。 */
internal object ScriptPluginRuntime {
    private const val MAX_INSTRUCTIONS = 500_000
    private const val MAX_REPLIES_PER_MESSAGE = 3
    private val main = Handler(Looper.getMainLooper())
    private val observedInstructions = ThreadLocal.withInitial { 0 }
    private val compiled = HashMap<String, CompiledScript>()
    private val worker = ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(32),
            { task -> Thread(task, "X-ScriptPlugin").apply { isDaemon = true } },
            ThreadPoolExecutor.DiscardOldestPolicy()
    )
    private val jsFactory = object : ContextFactory() {
        override fun makeContext(): JsContext = super.makeContext().apply {
            optimizationLevel = -1
            instructionObserverThreshold = 10_000
        }

        override fun observeInstructionCount(context: JsContext, instructionCount: Int) {
            val total = (observedInstructions.get() ?: 0) + instructionCount
            observedInstructions.set(total)
            if (total > MAX_INSTRUCTIONS) throw IllegalStateException("脚本执行指令超限")
        }
    }

    private data class CompiledScript(val source: String, val script: Script)

    fun install(context: FeatureContext, featureId: String) {
        val app = requireNotNull(context.appContext).applicationContext
        val scene = requireNotNull(context.targetClass("ai_text_scene"))
        val constructor = scene.getDeclaredConstructor(
                String::class.java, String::class.java, Integer.TYPE, Integer.TYPE,
                java.lang.Long.TYPE, String::class.java
        ).apply { isAccessible = true }
        check(WeChatNetQueue.install(context)) { "微信网络队列未就绪" }
        MessageInsertObserver.subscribe(context, featureId) { message ->
            if (message.isSend != 0 || message.talker.isNullOrBlank() ||
                    !FeatureSwitch.on(context.config, XConfig.KEY_SCRIPT_PLUGINS, XConfig.DEFAULT_SCRIPT_PLUGINS)) return@subscribe
            val account = SelfAccount.wxid(app)
            if (account.isBlank()) return@subscribe
            val plugins = runCatching { ScriptPluginStore.load(app, account) }.getOrDefault(emptyList())
                    .filter { it.enabled }
            plugins.forEach { plugin ->
                worker.execute { runPlugin(app, constructor, account, plugin, message) }
            }
        }
        context.hooks.onRollback { invalidate() }
        XLog.i(SCRIPT_TAG, "脚本插件消息回调已安装")
    }

    fun invalidate() {
        synchronized(compiled) { compiled.clear() }
    }

    private fun runPlugin(
            app: Context,
            constructor: Constructor<*>,
            account: String,
            plugin: ScriptPlugin,
            message: ChatBinding.MessageInfo
    ) {
        if (SelfAccount.wxid(app) != account || plugin.source.isBlank()) return
        try {
            observedInstructions.set(0)
            replyCount.set(0)
            jsFactory.call(ContextAction<Any?> { context ->
                context.setClassShutter(ClassShutter { false })
                val scope = context.initStandardObjects()
                val messageObject = messageObject(scope, message)
                val api = apiObject(scope, app, constructor, account, message)
                ScriptableObject.putProperty(scope, "message", messageObject)
                ScriptableObject.putProperty(scope, "api", api)
                val compiledScript = synchronized(compiled) {
                    compiled[plugin.id]?.takeIf { it.source == plugin.source }?.script
                            ?: context.compileString(plugin.source, plugin.name, 1, null).also {
                                compiled[plugin.id] = CompiledScript(plugin.source, it)
                            }
                }
                compiledScript.exec(context, scope)
                val callback = scope.get("onMessage", scope) as? Function
                callback?.call(context, scope, scope, arrayOf(messageObject, api))
                null
            })
        } catch (error: Throwable) {
            XLog.w(SCRIPT_TAG, "脚本「${plugin.name}」执行失败：${XLog.errorType(error)}")
        } finally {
            observedInstructions.remove()
            replyCount.remove()
        }
    }

    private fun messageObject(scope: Scriptable, message: ChatBinding.MessageInfo): ScriptableObject =
            NativeObject().apply {
                parentScope = scope
                prototype = ScriptableObject.getObjectPrototype(scope)
                put("id", this, message.msgId)
                put("time", this, message.createTimeSeconds)
                put("type", this, message.type)
                put("isSend", this, message.isSend != 0)
                put("talker", this, message.talker.orEmpty())
                put("sender", this, MessageXml.groupPrefix(message.content, message.isSend).orEmpty()
                        .substringBefore(':').trim())
                put("content", this, message.content.orEmpty())
            }

    private fun apiObject(
            scope: Scriptable,
            app: Context,
            constructor: Constructor<*>,
            account: String,
            message: ChatBinding.MessageInfo
    ): ScriptableObject {
        val api = NativeObject()
        api.parentScope = scope
        api.prototype = ScriptableObject.getObjectPrototype(scope)
        fun expose(name: String, action: (Array<Any?>) -> Any?) {
            val function = object : BaseFunction() {
                override fun call(
                        context: JsContext,
                        scope: Scriptable,
                        thisObject: Scriptable,
                        arguments: Array<Any?>
                ): Any? = action(arguments)
            }.apply {
                parentScope = scope
                prototype = ScriptableObject.getFunctionPrototype(scope)
            }
            ScriptableObject.putProperty(api, name, function)
        }
        expose("log") { args ->
            XLog.i(SCRIPT_TAG, "脚本日志：${scriptText(args.firstOrNull(), 1000)}")
            null
        }
        expose("toast") { args ->
            val text = scriptText(args.firstOrNull(), 160)
            if (text.isNotBlank() && SelfAccount.wxid(app) == account) {
                main.post {
                    if (SelfAccount.wxid(app) == account) Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
                }
            }
            null
        }
        expose("reply") { args ->
            val text = scriptText(args.firstOrNull(), 2000).trim()
            if (text.isEmpty() || message.talker.isNullOrBlank() || SelfAccount.wxid(app) != account) return@expose false
            val used = replyCount.get() ?: 0
            if (used >= MAX_REPLIES_PER_MESSAGE) return@expose false
            replyCount.set(used + 1)
            runCatching {
                val scene = constructor.newInstance(message.talker, text, 1, 0, 0L, null)
                if (SelfAccount.wxid(app) == account) WeChatNetQueue.send(scene) else false
            }.getOrDefault(false)
        }
        return api
    }

    private val replyCount = ThreadLocal<Int>()

    private fun scriptText(value: Any?, limit: Int): String =
            runCatching { JsContext.toString(value) }.getOrDefault("").take(limit)
}

/** 本地 JavaScript 脚本插件。 */
class ScriptPluginsFeature : Feature {
    override val spec: FeatureSpec = FeatureRegistry.find("script_plugins")!!

    override fun install(context: FeatureContext) {
        ScriptPluginRuntime.install(context, spec.id)
    }
}
