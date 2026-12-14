package com.x.feature

import android.content.SharedPreferences
import com.tencent.mm.pointers.PInt
import com.tencent.mm.pointers.PString
import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.diagnostics.MemoryPreferences
import com.x.diagnostics.XDiagnostics
import com.x.feature.wechat.AntiRevokeFeature
import com.x.feature.wechat.FakeConfig
import com.x.feature.wechat.OfficialAccountAdsFeature
import com.x.hook.HookManager
import io.github.libxposed.api.XposedInterface
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Executable
import java.lang.reflect.Proxy

class FeatureInstallationTest {
    interface Callback {
        fun onGYNetEnd(a: Any?, b: Any?, c: Any?, d: Any?, response: Any?, f: Any?)
    }
    class Target {
        fun run() {}
        fun dispatch(type: Int, request: Any?, callback: Callback?) {}
    }
    class Message(var type: Int = 10000,
                  @JvmField var field_talker: String = "group@chatroom",
                  @JvmField var field_content: String = "撤回提示 12:34")
    @Suppress("UNUSED_PARAMETER")
    class RevokeTargets {
        fun revoke(a: String, b: Long, c: Any?, d: String, e: String, f: String) {}
        fun identity(talker: String, id: Long): Message = Message()
        fun digest(message: Message, body: PString, sender: PString, type: PInt, flag: Boolean): String = ""
        fun formatter(context: android.content.Context, text: String, sender: String,
                      type: Int, message: Message): String = ""
    }
    private val target = Target::class.java.getDeclaredMethod("run")
    private val callback = XposedInterface.Hooker { it.proceed() }

    private class Hooks {
        var reject = "bad"
        val live = linkedSetOf<String>()
        val installCounts = linkedMapOf<String, Int>()
        val callbacks = linkedMapOf<String, XposedInterface.Hooker>()
        val framework = Proxy.newProxyInstance(XposedInterface::class.java.classLoader,
                arrayOf(XposedInterface::class.java)) { _, method, args ->
            check(method.name == "hook")
            val executable = args!![0] as Executable
            object : XposedInterface.HookBuilder {
                var hookId: String? = null
                override fun setId(value: String?): XposedInterface.HookBuilder = apply { hookId = value }
                override fun setPriority(value: Int): XposedInterface.HookBuilder = this
                override fun setExceptionMode(value: XposedInterface.ExceptionMode): XposedInterface.HookBuilder = this
                override fun intercept(hooker: XposedInterface.Hooker): XposedInterface.HookHandle {
                    val id = checkNotNull(hookId)
                    check(id != reject) { "rejected" }
                    installCounts[id] = (installCounts[id] ?: 0) + 1
                    live.add(id)
                    callbacks[id] = hooker
                    return object : XposedInterface.HookHandle {
                        override fun getExecutable() = executable
                        override fun getId(): String = id
                        override fun unhook() { live.remove(id); callbacks.remove(id) }
                        override fun replaceHook(hooker: XposedInterface.Hooker) = this
                    }
                }
            }
        } as XposedInterface
    }

    private fun feature(id: String, action: (FeatureContext) -> Unit) = object : Feature {
        override val spec = FeatureSpec(id = id, label = id, summary = id, defaultEnabled = true)
        override fun install(context: FeatureContext) = action(context)
    }
    private fun context(hooks: Hooks, targets: Map<String, List<Any>> = emptyMap(),
                        diagnostics: SharedPreferences? = null, config: ConfigSource = FakeConfig()) =
            FeatureContext(HookManager(hooks.framework,"test"), config, targets,
                    javaClass.classLoader!!, diagnostics = diagnostics)

    private fun revokeTargets(digest: String? = "digest", identity: Boolean = true): Map<String, List<Any>> {
        val methods = RevokeTargets::class.java.declaredMethods.associateBy { it.name }
        return buildMap {
            put("revoke_entry", listOf(methods.getValue("revoke")))
            if (identity) put("message_identity", listOf(methods.getValue("identity")))
            if (digest != null) put("message_digest", listOf(methods.getValue(digest)))
        }
    }

    private fun digestChain(args: List<Any>, original: () -> Any?): XposedInterface.Chain =
            Proxy.newProxyInstance(XposedInterface.Chain::class.java.classLoader,
                    arrayOf(XposedInterface.Chain::class.java)) { _, method, _ ->
                when (method.name) {
                    "getArgs" -> args
                    "proceed" -> original()
                    else -> null
                }
            } as XposedInterface.Chain

    @Test fun `摘要缺失或签名失配保留主防撤回并记录部分可用`() {
        for ((digest, identity) in listOf(null to true, "formatter" to true, "digest" to false)) {
            val hooks = Hooks()
            val prefs = MemoryPreferences()
            XDiagnostics.setEnabled(prefs, "anti_revoke", true)
            val report = FeatureManager(features = listOf(AntiRevokeFeature())).install(context(hooks,
                    revokeTargets(digest, identity), prefs,
                    FakeConfig(mapOf(XConfig.KEY_ANTI_REVOKE to true))))
            assertTrue("anti_revoke" in report.installed)
            assertTrue(report.failed.isEmpty())
            assertTrue("x.anti_revoke.block" in hooks.live)
            assertFalse("x.anti_revoke.digest" in hooks.live)
            assertEquals("PARTIAL", prefs.getString(XDiagnostics.stateKey("anti_revoke"), null))
            assertEquals("消息摘要能力不可用：" + if (digest == null) "目标未解析" else "参数签名不符",
                    prefs.getString(XDiagnostics.installationKey("anti_revoke"), null))
        }
    }

    @Test fun `摘要成功挂钩只清除自身旧问题`() {
        for (old in listOf("消息摘要能力不可用：参数签名不符", "撤回提示写入失败")) {
            val hooks = Hooks()
            val prefs = MemoryPreferences()
            XDiagnostics.recordFeatureIssue(prefs, "anti_revoke", old, false)
            AntiRevokeFeature().install(context(hooks, revokeTargets(), prefs))
            assertEquals(1, hooks.installCounts["x.anti_revoke.digest"])
            assertEquals(if (old.startsWith("消息摘要能力不可用：")) null else old,
                    prefs.getString(XDiagnostics.installationKey("anti_revoke"), null))
        }
    }

    @Test fun `摘要钩子安装失败保留主功能和旧问题`() {
        val hooks = Hooks().apply { reject = "x.anti_revoke.digest" }
        val prefs = MemoryPreferences()
        val old = "消息摘要能力不可用：目标未解析"
        XDiagnostics.recordFeatureIssue(prefs, "anti_revoke", old, false)
        val report = FeatureManager(features = listOf(AntiRevokeFeature()))
                .install(context(hooks, revokeTargets(), prefs))
        assertTrue("anti_revoke" in report.installed)
        assertTrue("anti_revoke" in report.partial)
        assertTrue("x.anti_revoke.block" in hooks.live)
        assertFalse("x.anti_revoke.digest" in hooks.live)
        assertEquals(old, prefs.getString(XDiagnostics.installationKey("anti_revoke"), null))
    }

    @Test fun `群系统摘要先调用一次原方法再按正文发送者顺序写指针`() {
        val hooks = Hooks()
        AntiRevokeFeature().install(context(hooks, revokeTargets(), config =
                FakeConfig(mapOf(XConfig.KEY_ANTI_REVOKE to true))))
        val message = Message()
        val body = PString("before body")
        val sender = PString("before sender")
        val type = PInt(7)
        var calls = 0
        val result = hooks.callbacks.getValue("x.anti_revoke.digest").intercept(
                digestChain(listOf(message, body, sender, type, true)) {
                    calls++
                    assertEquals("before body", body.value)
                    assertEquals("before sender", sender.value)
                    body.value = "native body"
                    sender.value = "native sender"
                    type.value = 8
                    "native"
                })
        assertEquals(message.field_content, result)
        assertEquals(message.field_content, body.value)
        assertEquals("", sender.value)
        assertEquals(8, type.value)
        assertEquals(1, calls)
    }

    @Test fun `摘要开关关闭及普通消息保持宿主结果和输出指针`() {
        val cases = listOf(
                Triple(true, false, Message()), Triple(false, true, Message()),
                Triple(true, true, Message(type = 1)),
                Triple(true, true, Message(field_talker = "friend")),
                Triple(true, true, Message(field_content = "")))
        for ((enabled, antiRevoke, message) in cases) {
            val hooks = Hooks()
            AntiRevokeFeature().install(context(hooks, revokeTargets(), config = FakeConfig(mapOf(
                    XConfig.KEY_ENABLED to enabled, XConfig.KEY_ANTI_REVOKE to antiRevoke))))
            val body = PString()
            val sender = PString()
            var calls = 0
            assertEquals("native", hooks.callbacks.getValue("x.anti_revoke.digest").intercept(
                    digestChain(listOf(message, body, sender, PInt(), true)) {
                        calls++
                        body.value = "native body"
                        sender.value = "native sender"
                        "native"
                    }))
            assertEquals("native body", body.value)
            assertEquals("native sender", sender.value)
            assertEquals(1, calls)
        }
    }

    @Test fun `摘要宿主异常只传播一次且不写输出指针`() {
        val hooks = Hooks()
        AntiRevokeFeature().install(context(hooks, revokeTargets(), config =
                FakeConfig(mapOf(XConfig.KEY_ANTI_REVOKE to true))))
        val body = PString("body")
        val sender = PString("sender")
        val expected = IllegalStateException("native failure")
        var calls = 0
        try {
            hooks.callbacks.getValue("x.anti_revoke.digest").intercept(
                    digestChain(listOf(Message(), body, sender, PInt(), true)) {
                        calls++
                        throw expected
                    })
            fail("宿主异常应传播")
        } catch (actual: IllegalStateException) {
            assertSame(expected, actual)
        }
        assertEquals(1, calls)
        assertEquals("body", body.value)
        assertEquals("sender", sender.value)
    }

    @Test fun `同轮校验安装上下文和重试共享补解析结果含未命中`() {
        val hooks = Hooks()
        val calls = linkedMapOf<String, Int>()
        val base = FeatureContext(HookManager(hooks.framework, "test"), FakeConfig(), emptyMap(),
                javaClass.classLoader!!, fallback = com.x.adapt.TargetFallback { id ->
                    calls[id] = (calls[id] ?: 0) + 1
                    if (id == "found") listOf(target) else emptyList()
                })
        assertTrue(base.has("found"))
        assertFalse(base.has("missing"))
        val installation = base.newInstallation(base.hooks.forFeature { _, _ -> })
        val shared = installation.withHooks(installation.hooks)
        assertEquals(target, installation.target("found"))
        assertEquals(listOf(target), shared.targetList("found"))
        assertFalse(shared.has("missing"))
        val retry = base.newInstallation(base.hooks.forFeature { _, _ -> })
        assertFalse(retry.has("missing"))
        assertEquals(mapOf("found" to 1, "missing" to 1), calls)
    }

    @Test fun `新解析轮次不复用上一轮未命中`() {
        val hooks = Hooks()
        var available = false
        var calls = 0
        fun next() = FeatureContext(HookManager(hooks.framework, "test"), FakeConfig(), emptyMap(),
                javaClass.classLoader!!, fallback = com.x.adapt.TargetFallback {
                    calls++
                    if (available) listOf(target) else emptyList()
                })
        assertFalse(next().has("late"))
        available = true
        assertEquals(target, next().target("late"))
        assertEquals(2, calls)
    }

    @Test fun `吞掉必需hook失败也不能登记已安装且其他功能继续安装`() {
        val hooks = Hooks()
        val bad = feature("test_bad") { context ->
            context.hooks.hook(target, callback, "first")
            context.hooks.hook(target, callback, "bad")
        }
        val good = feature("test_good") { it.hooks.hook(target, callback, "good") }
        val manager = FeatureManager(features = listOf(bad,good))
        val report = manager.install(context(hooks))
        assertEquals(setOf(good.spec.id), report.installed)
        assertTrue(report.failed.containsKey(bad.spec.id))
        assertFalse("first" in hooks.live)
        assertTrue("good" in hooks.live)
    }

    @Test fun `可选失败报告部分可用并保留主功能`() {
        val hooks = Hooks()
        val feature = feature("test_partial") { context ->
            context.hooks.hook(target, callback, "required")
            context.hooks.optionalHook(target, callback, "bad")
        }
        val report = FeatureManager(features = listOf(feature)).install(context(hooks))
        assertTrue(feature.spec.id in report.installed)
        assertTrue(feature.spec.id in report.partial)
        assertTrue(report.failed.isEmpty())
        assertTrue("required" in hooks.live)
    }

    @Test fun `等待缓存期间关闭总开关会阻止普通功能补装`() {
        val flags = mutableMapOf(XConfig.KEY_ENABLED to true)
        val hooks = Hooks()
        val delayed = feature("late") { it.hooks.hook(target, callback, "late") }
        val manager = FeatureManager(features = listOf(delayed))
        val base = context(hooks, config = FakeConfig(flags))
        flags[XConfig.KEY_ENABLED] = false
        assertEquals(0, manager.reinstall(base))
        assertFalse("late" in hooks.live)
        flags[XConfig.KEY_ENABLED] = true
        assertEquals(1, manager.reinstall(base))
    }

    @Test fun `一个目标补解析异常不影响同进程的其他功能`() {
        val hooks = Hooks()
        val base = FeatureContext(HookManager(hooks.framework, "test"), FakeConfig(), emptyMap(),
                javaClass.classLoader!!, fallback = com.x.adapt.TargetFallback { error("missing") })
        val other = feature("independent") { it.hooks.hook(target, callback, "ok") }
        val report = FeatureManager(features = listOf(AntiRevokeFeature(), other)).install(base)
        assertTrue("anti_revoke" in report.failed)
        assertEquals(setOf("independent"), report.installed)
    }

    @Test fun `补装失败继续回滚而成功补装后不重复安装`() {
        val hooks = Hooks()
        val feature = feature("test_reinstall") { context ->
            context.hooks.hook(target, callback, "first")
            context.hooks.hook(target, callback, "bad")
        }
        val manager = FeatureManager(features = listOf(feature))
        val context = context(hooks)
        assertEquals(0, manager.reinstall(context))
        assertFalse("first" in hooks.live)
        hooks.reject = "none"
        assertEquals(1, manager.reinstall(context))
        assertEquals(0, manager.reinstall(context))
        assertEquals(1, manager.installedCount())
    }

    @Test fun `成功补装清除旧安装问题并保留失败计数`() {
        val id = com.x.feature.wechat.WeChatFeatures.HOST_DIAGNOSTICS.id
        val prefs = MemoryPreferences()
        val hooks = Hooks()
        val f = feature(id) { it.hooks.hook(target, callback, "bad") }
        val manager = FeatureManager(features = listOf(f))
        val base = context(hooks, diagnostics = prefs)
        val failed = manager.install(base)
        XDiagnostics.recordFeatureStates(prefs, "wechat", com.x.adapt.TargetReport(),
                failed.installed, failed.failed)
        prefs.edit().putLong(XDiagnostics.failuresKey(id), 7L).apply()
        assertNotNull(XDiagnostics.installationIssue(prefs, id))
        hooks.reject = "none"
        assertEquals(1, manager.reinstall(base))
        assertFalse(prefs.contains(XDiagnostics.installationKey(id)))
        assertFalse(prefs.contains(XDiagnostics.issueSourceKey(id)))
        assertFalse(prefs.contains(XDiagnostics.errorKey(id)))
        assertEquals(7L, prefs.getLong(XDiagnostics.failuresKey(id), 0L))
        assertEquals(0, manager.reinstall(base))
    }

    @Test fun `成功安装不清除运行期问题或安装期间产生的新问题`() {
        for (runtime in listOf(false, true)) {
            val id = "test_new_issue_$runtime"
            val prefs = MemoryPreferences()
            XDiagnostics.recordInstallIssue(prefs, id, "old", true)
            val expected = XDiagnostics.installationIssue(prefs, id)!!
            val f = feature(id) {
                it.hooks.hook(target, callback, "good")
                if (runtime) XDiagnostics.recordFeatureIssue(prefs, id, expected, false)
                else XDiagnostics.recordInstallIssue(prefs, id, "new", true)
            }
            assertEquals(setOf(id), FeatureManager(features = listOf(f))
                    .install(context(Hooks(), diagnostics = prefs)).installed)
            assertEquals(if (runtime) "runtime" else "install",
                    prefs.getString(XDiagnostics.issueSourceKey(id), null))
            assertEquals(if (runtime) expected else "必需钩子安装失败：new",
                    prefs.getString(XDiagnostics.installationKey(id), null))
        }
    }

    @Test fun `失败补装及可选失败不清除旧安装问题`() {
        for (optional in listOf(false, true)) {
            val id = "test_still_failed_$optional"
            val prefs = MemoryPreferences()
            XDiagnostics.recordInstallIssue(prefs, id, "old", true)
            val expected = XDiagnostics.installationIssue(prefs, id)
            val f = feature(id) {
                it.hooks.hook(target, callback, "good")
                if (optional) it.hooks.optionalHook(target, callback, "bad")
                else it.hooks.hook(target, callback, "bad")
            }
            assertEquals(if (optional) 1 else 0, FeatureManager(features = listOf(f))
                    .reinstall(context(Hooks(), diagnostics = prefs)))
            assertEquals(expected, XDiagnostics.installationIssue(prefs, id))
        }
    }

    @Test fun `安装抛异常后失效上下文不能在后台补挂钩子`() {
        val hooks = Hooks()
        var deferred: FeatureContext? = null
        val feature = feature("test_deferred") { context ->
            deferred = context
            context.hooks.hook(target, callback, "first")
            error("install failure")
        }
        FeatureManager(features = listOf(feature)).install(context(hooks))
        assertNull(deferred!!.hooks.hook(target, callback, "late"))
        assertFalse("late" in hooks.live)
        assertFalse("first" in hooks.live)
    }

    @Test fun `公众号两个独立功能只安装一个共享网络入口`() {
        val hooks = Hooks()
        val dispatch = Target::class.java.getDeclaredMethod("dispatch", Int::class.javaPrimitiveType,
                Any::class.java, Callback::class.java)
        val features = listOf(OfficialAccountAdsFeature(true), OfficialAccountAdsFeature(false))
        val report = FeatureManager(features = features).install(
                context(hooks, mapOf("net_scene_dispatch" to listOf(dispatch))))
        assertEquals(features.map { it.spec.id }.toSet(), report.installed)
        assertTrue(report.failed.isEmpty())
        assertEquals(1, hooks.installCounts["x.official_ads.response"])
    }

    @Test fun `空安装失败而显式纯注册成功`() {
        val hooks = Hooks()
        val empty = feature("empty") { }
        val pure = feature("pure") { it.markPureRegistration() }
        val report = FeatureManager(features = listOf(empty, pure)).install(context(hooks))
        assertEquals(setOf("pure"), report.installed)
        assertTrue("empty" in report.failed)
    }

    @Test fun `延迟能力等待实际钩子成功再登记且保留其他能力`() {
        val hooks = Hooks()
        lateinit var later: FeatureContext
        val deferred = feature("deferred") { later = it; it.markDeferredInstallation("等待服务") }
        val partial = feature("partial") {
            it.hooks.hook(target, callback, "list")
            it.markDeferredInstallation("等待推送")
        }
        val manager = FeatureManager(features = listOf(deferred, partial))
        val report = manager.install(context(hooks))
        assertEquals(setOf("partial"), report.installed)
        assertEquals(setOf("deferred", "partial"), report.deferred.keys)
        later.completeDeferredInstallation()
        assertEquals(1, manager.installedCount())
        later.hooks.hook(target, callback, "late")
        later.completeDeferredInstallation()
        assertEquals(2, manager.installedCount())
    }

    @Test fun `空共享注册不能伪装为实际钩子`() {
        val f = feature("empty_shared") { it.hooks.shared("empty") { } }
        assertTrue("empty_shared" in FeatureManager(features = listOf(f)).install(context(Hooks())).failed)
    }

    @Test fun `聊天菜单共享所有创建点击目标且功能回滚移除动作`() {
        val hooks = Hooks()
        var actions = 0
        val bad = feature("menu_bad") { context ->
            com.x.feature.wechat.ChatMenuHost.install(context)
            com.x.feature.wechat.ChatMenuHost.register(context, com.x.feature.wechat.ChatMenuAction(
                    12345, "test", "test", "test", run = { _, _, _ -> actions++; true }))
            error("rollback")
        }
        val good = feature("menu_good") { com.x.feature.wechat.ChatMenuHost.install(it) }
        val other = Target::class.java.getDeclaredMethod("dispatch", Int::class.javaPrimitiveType,
                Any::class.java, Callback::class.java)
        val base = context(hooks, mapOf("chat_bind" to listOf(target),
                "message_menu_create" to listOf(target, other),
                "message_menu_click" to listOf(target, other)))
        val report = FeatureManager(features = listOf(bad, good)).install(base)
        assertTrue("menu_bad" in report.failed)
        assertTrue("menu_good" in report.installed)
        for (id in listOf("x.chat.bind", "x.chat.menu.create.0", "x.chat.menu.create.1",
                "x.chat.menu.click.0", "x.chat.menu.click.1")) assertEquals(1, hooks.installCounts[id])
        var nativeCalls = 0
        val chain = Proxy.newProxyInstance(XposedInterface.Chain::class.java.classLoader,
                arrayOf(XposedInterface.Chain::class.java)) { _, method, _ ->
            when (method.name) {
                "getArgs" -> listOf(12345)
                "proceed" -> { nativeCalls++; "native" }
                else -> null
            }
        } as XposedInterface.Chain
        assertEquals("native", hooks.callbacks.getValue("x.chat.menu.click.0").intercept(chain))
        assertEquals(0, actions)
        assertEquals(1, nativeCalls)
    }

    @Test fun `共享生命周期按页面身份暂停销毁并在回滚后移除回调`() {
        val hooks = Hooks()
        val owned = context(hooks).hooks.forFeature { _, _ -> }
        var resumes = 0
        com.x.host.XActivity.observe(owned, onResumed = { resumes++ })
        com.x.host.XActivity.observe(owned)
        assertEquals(1, hooks.installCounts["x.activity.onResume"])
        val first = android.app.Activity()
        val second = android.app.Activity()
        com.x.host.XActivity.noteResumed(first)
        com.x.host.XActivity.noteResumed(second)
        com.x.host.XActivity.notePaused(first)
        assertSame(second, com.x.host.XActivity.current())
        com.x.host.XActivity.noteDestroyed(second)
        assertNull(com.x.host.XActivity.current())
        owned.rollback()
        com.x.host.XActivity.noteResumed(first)
        assertEquals(2, resumes)
        com.x.host.XActivity.notePaused(first)
        assertNull(com.x.host.XActivity.current())
    }
}
