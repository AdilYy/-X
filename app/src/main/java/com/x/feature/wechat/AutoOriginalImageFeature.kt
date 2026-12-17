package com.x.feature.wechat

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.config.XSettings
import com.x.core.Reflect
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

private const val TAG = "X/AutoOriginal"

/** 自动原图：发图自动勾选原图，查看大图自动点「查看原图」。 */
class AutoOriginalImageFeature : Feature {

    /** 功能元数据。 */
    override val spec: FeatureSpec = FeatureRegistry.find("auto_original_image")!!

    private val main = Handler(Looper.getMainLooper())

    /** 已经处理过大图页，避免同一张图反复点击。 */
    private val handled = Collections.newSetFromMap(WeakHashMap<Activity, Boolean>())

    /** 待执行的大图点击任务。 */
    private val pending = WeakHashMap<Activity, Runnable>()

    /** 已经挂过的翻页回调。 */
    private val hookedPages = Collections.newSetFromMap(WeakHashMap<Method, Boolean>())

    /** 安装发送页与原图查看钩子。 */
    override fun install(context: FeatureContext) {
        val sendPages = listOfNotNull(
                context.target("gallery_send_page"),
                context.target("gallery_send_page_alt")
        )
        if (sendPages.isNotEmpty()) hookSendPages(context, sendPages)
        hookGallery(context)
        XLog.i(TAG, "自动原图已接管：发送页=${sendPages.size}，" +
                "大图页=${context.target("chat_gallery_resume") != null}")
    }

    /** 发送页：按会话来源给 Intent 带上「原图」标记。 */
    private fun hookSendPages(context: FeatureContext, methods: List<Method>) {
        val config = context.config
        val diagnostics = context.diagnostics
        val id = spec.id
        for ((index, method) in methods.withIndex()) {
            context.hooks.hook(
                    method,
                    XposedInterface.Hooker { chain ->
                        if (enabled(config, XSettings.KEY_AUTO_ORIGINAL_SEND,
                                        XSettings.DEFAULT_AUTO_ORIGINAL_SEND)) {
                            val activity = chain.thisObject as? Activity
                            if (activity != null && isChatImageSend(activity.intent)) {
                                activity.intent.putExtra(EXTRA_RAW_IMAGE, true)
                                activity.intent.putExtra(EXTRA_SEND_RAW_IMAGE, true)
                                XDiagnostics.hit(diagnostics, id)
                            }
                        }
                        chain.proceed()
                    },
                    "x.auto_original.send.$index"
            )
        }
    }

    /** 聊天大图页：进入或翻页后点一次「查看原图」。 */
    private fun hookGallery(context: FeatureContext) {
        val config = context.config
        val diagnostics = context.diagnostics
        val id = spec.id
        val resume = context.target("chat_gallery_resume")
        val destroy = context.target("chat_gallery_destroy")
        if (resume != null) {
            context.hooks.hook(
                    resume,
                    XposedInterface.Hooker { chain ->
                        val result = chain.proceed()
                        val activity = chain.thisObject as? Activity
                        if (activity != null && enabled(config, XSettings.KEY_AUTO_ORIGINAL_VIEW,
                                        XSettings.DEFAULT_AUTO_ORIGINAL_VIEW)) {
                            bindPageCallback(context, activity)
                            schedule(activity, config, diagnostics, id, 0L)
                        }
                        result
                    },
                    "x.auto_original.resume"
            )
        }
        if (destroy != null) {
            context.hooks.hook(
                    destroy,
                    XposedInterface.Hooker { chain ->
                        val activity = chain.thisObject as? Activity
                        if (activity != null) {
                            handled.remove(activity)
                            pending.remove(activity)?.let(main::removeCallbacks)
                        }
                        chain.proceed()
                    },
                    "x.auto_original.destroy"
            )
        }
    }

    /** 翻页后重新点一次，保证翻到的下一张也走原图。 */
    private fun bindPageCallback(context: FeatureContext, activity: Activity) {
        val listener = fieldByType(activity, PAGE_LISTENER) ?: return
        val callback = Reflect.methodOrNull(listener.javaClass, "onPageSelected", Integer.TYPE)
                ?: return
        if (!hookedPages.add(callback)) return
        val config = context.config
        val diagnostics = context.diagnostics
        val id = spec.id
        val host = activity.javaClass
        try {
            context.hooks.hook(
                    callback,
                    XposedInterface.Hooker { chain ->
                        val result = chain.proceed()
                        val owner = fieldByType(chain.thisObject, host.name) as? Activity
                        if (owner != null && enabled(config, XSettings.KEY_AUTO_ORIGINAL_VIEW,
                                        XSettings.DEFAULT_AUTO_ORIGINAL_VIEW)) {
                            handled.remove(owner)
                            schedule(owner, config, diagnostics, id, PAGE_DELAY_MS)
                        }
                        result
                    },
                    "x.auto_original.page"
            )
        } catch (t: Throwable) {
            hookedPages.remove(callback)
            XLog.w(TAG, "翻页回调安装失败：${t.javaClass.simpleName}")
        }
    }

    /** 延迟点击原图按钮，失败按梯度重试。 */
    private fun schedule(
            activity: Activity,
            config: ConfigSource,
            diagnostics: SharedPreferences?,
            id: String,
            delayMs: Long
    ) {
        if (!handled.add(activity)) return
        pending.remove(activity)?.let(main::removeCallbacks)
        val task = object : Runnable {
            private var index = 0

            override fun run() {
                if (activity.isFinishing || activity.isDestroyed ||
                        !enabled(config, XSettings.KEY_AUTO_ORIGINAL_VIEW,
                                XSettings.DEFAULT_AUTO_ORIGINAL_VIEW)) {
                    handled.remove(activity)
                    pending.remove(activity)
                    return
                }
                if (clickOriginal(activity)) {
                    pending.remove(activity)
                    XDiagnostics.hit(diagnostics, id)
                    return
                }
                if (index < RETRY_DELAYS.size) {
                    main.postDelayed(this, RETRY_DELAYS[index++])
                } else {
                    handled.remove(activity)
                    pending.remove(activity)
                }
            }
        }
        pending[activity] = task
        main.postDelayed(task, delayMs)
    }

    /** 按资源名找「查看原图」按钮并点击。 */
    private fun clickOriginal(activity: Activity): Boolean {
        for (name in ORIGINAL_ACTION_IDS) {
            val viewId = activity.resources.getIdentifier(name, "id", activity.packageName)
            if (viewId == 0) continue
            val button = activity.findViewById<View>(viewId) ?: continue
            if (!button.isShown || !button.isEnabled || button.alpha <= 0f) continue
            if (button.width <= 0 || button.height <= 0) continue
            if (!button.hasOnClickListeners()) continue
            button.performClick()
            return true
        }
        return clickOriginalByText(activity)
    }

    /** 资源名不命中时按按钮文案找「查看原图」，沿父节点点到最近的监听者。 */
    private fun clickOriginalByText(activity: Activity): Boolean {
        val decor = activity.window?.decorView ?: return false
        val matches = ArrayList<TextView>()
        collectTextViews(decor, matches)
        val labels = ArrayList<String>()
        val stringId = activity.resources.getIdentifier(RESOURCE_NAME, "string", activity.packageName)
        if (stringId != 0) {
            runCatching { activity.resources.getString(stringId) }.getOrNull()?.let(labels::add)
        }
        labels.addAll(ORIGINAL_LABELS)
        val candidates = matches.filter { view ->
            val text = view.text?.toString()?.trim().orEmpty()
            text.isNotEmpty() && labels.any { it.isNotBlank() && text.startsWith(it, ignoreCase = true) }
        }
        val targets = java.util.IdentityHashMap<View, Boolean>()
        for (candidate in candidates) clickableAncestor(candidate)?.let { targets[it] = true }
        val target = targets.keys.singleOrNull() ?: return false
        if (!target.isShown || !target.isEnabled || target.alpha <= 0f) return false
        if (target.width <= 0 || target.height <= 0) return false
        target.performClick()
        return true
    }

    /** 收集可见子树里的文本视图。 */
    private fun collectTextViews(view: View, out: MutableList<TextView>) {
        if (!view.isShown) return
        if (view is TextView) out.add(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) collectTextViews(view.getChildAt(index), out)
        }
    }

    /** 自身或三层内祖先里第一个带监听且可点的节点。 */
    private fun clickableAncestor(view: View): View? {
        var current: View? = view
        var depth = 0
        while (current != null && depth < 4) {
            if (current.hasOnClickListeners() && current.isShown && current.isEnabled) return current
            current = current.parent as? View
            depth++
        }
        return null
    }

    private fun isChatImageSend(intent: Intent?): Boolean {
        if (intent == null) return false
        if (intent.getIntExtra(EXTRA_SOURCE_TYPE, CHAT_SOURCE_TYPE) != CHAT_SOURCE_TYPE) return false
        return !intent.getStringExtra(EXTRA_TARGET_USER).isNullOrBlank()
    }

    private fun enabled(config: ConfigSource, key: String, default: Boolean): Boolean =
            FeatureSwitch.on(config, XConfig.KEY_AUTO_ORIGINAL_IMAGE,
                    XConfig.DEFAULT_AUTO_ORIGINAL_IMAGE) &&
                    config.getBoolean(key, default)

    /** 沿父类链找指定类型的实例字段。 */
    private fun fieldByType(owner: Any?, typeName: String): Any? {
        if (owner == null) return null
        var current: Class<*>? = owner.javaClass
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (!matchesType(field, typeName)) continue
                try {
                    field.isAccessible = true
                    field.get(owner)?.let { return it }
                } catch (_: Throwable) {
                }
            }
            current = current.superclass
        }
        return null
    }

    private fun matchesType(field: Field, typeName: String): Boolean {
        val type = field.type
        if (type.name == typeName) return true
        if (typeName == PAGE_LISTENER) return type.interfaces.any { it.name == PAGE_LISTENER }
        return false
    }

    companion object {
        private const val PAGE_LISTENER = "androidx.viewpager.widget.ViewPager\$OnPageChangeListener"

        /** 聊天发图的来源标记与目标会话。 */
        private const val EXTRA_SOURCE_TYPE = "query_source_type"
        private const val EXTRA_TARGET_USER = "GalleryUI_ToUser"
        private const val CHAT_SOURCE_TYPE = 3

        /** 发送原图标记，两个版本各认一个。 */
        private const val EXTRA_RAW_IMAGE = "key_send_raw_image"
        private const val EXTRA_SEND_RAW_IMAGE = "send_raw_img"

        /** 图片与原视频的原图按钮资源名。 */
        private val ORIGINAL_ACTION_IDS = listOf("cnb", "p1o", "pic_video_read_origin")

        /** 大图页按钮文案的资源名。 */
        private const val RESOURCE_NAME = "pic_video_read_origin"

        /** 按钮文案兜底：简繁与英文。 */
        private val ORIGINAL_LABELS = listOf(
                "查看原图", "查看原圖", "查看原视频", "查看原視頻", "View original"
        )

        private const val PAGE_DELAY_MS = 80L
        private val RETRY_DELAYS = longArrayOf(80L, 160L, 320L, 640L, 1000L)
    }
}
