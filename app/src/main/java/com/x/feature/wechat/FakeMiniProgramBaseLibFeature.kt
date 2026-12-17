package com.x.feature.wechat

import com.x.config.XConfig
import com.x.core.Reflect
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec
import io.github.libxposed.api.XposedInterface
import org.json.JSONObject
import java.lang.reflect.Modifier

private const val TAG = "X/MiniBaseLib"

/**
 * 兼容低版本小程序：伪装基础库版本，并清理小程序内的升级跳转地址。
 *
 * 三处入口分别安装：启动请求的 libVersion 参数、基础库版本读取返回值、内部打开地址。
 * 任一入口失配只影响那一条，不放弃其余入口；只改已识别为微信升级地址的 URL，其它照常交给宿主。
 */
class FakeMiniProgramBaseLibFeature : Feature {

    /** 功能元数据。 */
    override val spec: FeatureSpec = FeatureRegistry.find("fake_mini_program_base_lib")!!

    /** 安装三处基础库伪装入口。 */
    override fun install(context: FeatureContext) {
        var installed = 0
        installed += installLaunch(context)
        installed += installReader(context)
        installed += installOpenUrl(context)
        XLog.i(TAG, "基础库伪装已安装 $installed/$TOTAL 处入口")
        if (installed == 0) {
            XDiagnostics.recordFeatureIssue(
                    context.diagnostics, spec.id, "基础库伪装三处目标全部未命中", required = true
            )
        } else if (installed < TOTAL) {
            XDiagnostics.recordFeatureIssue(
                    context.diagnostics, spec.id,
                    "基础库伪装只安装 $installed/$TOTAL 处，请求、读取或跳转未完整覆盖",
                    required = false
            )
        }
    }

    /** 启动请求构造器：改写 libVersion 参数。 */
    private fun installLaunch(context: FeatureContext): Int {
        val type = context.targetClass("appbrand_launch_request") ?: return 0
        val launch = type.declaredConstructors.firstOrNull { isLaunchShape(it.parameterTypes) } ?: run {
            XLog.w(TAG, "启动请求构造器形状不匹配：${type.name}")
            return 0
        }
        launch.isAccessible = true
        val handle = context.hooks.hook(
                launch,
                XposedInterface.Hooker { chain ->
                    if (!enabled(context)) return@Hooker chain.proceed()
                    val args = chain.getArgs().toTypedArray()
                    if (args.size <= LIB_VERSION_ARG_INDEX || args[LIB_VERSION_ARG_INDEX] !is Int) {
                        return@Hooker chain.proceed()
                    }
                    args[LIB_VERSION_ARG_INDEX] = SPOOFED_LIB_VERSION
                    chain.proceed(args)
                },
                "x.mini_base_lib.launch"
        )
        return if (handle != null) 1 else 0
    }

    /** 基础库版本读取：返回伪装后的版本号。 */
    private fun installReader(context: FeatureContext): Int {
        val reader = Reflect.classOf(ABS_READER, context.loader) ?: run {
            XLog.w(TAG, "未找到 $ABS_READER")
            return 0
        }
        val method = Reflect.methodOrNull(reader, "L")?.takeIf {
            it.returnType == Integer.TYPE && it.parameterCount == 0 &&
                    !Modifier.isStatic(it.modifiers) && !Modifier.isAbstract(it.modifiers) &&
                    !it.isSynthetic
        } ?: run {
            XLog.w(TAG, "AbsReader#L 未命中")
            return 0
        }
        val handle = context.hooks.hook(
                method,
                XposedInterface.Hooker { chain ->
                    if (!enabled(context)) return@Hooker chain.proceed()
                    val result = chain.proceed()
                    if (result is Int) SPOOFED_LIB_VERSION else result
                },
                "x.mini_base_lib.reader"
        )
        return if (handle != null) 1 else 0
    }

    /** 内部打开地址：清空已识别的微信升级 URL。 */
    private fun installOpenUrl(context: FeatureContext): Int {
        val method = context.target("appbrand_private_open_url") ?: return 0
        if (!isPrivateOpenUrl(method)) {
            XLog.w(TAG, "private_open_url 签名不符：$method")
            return 0
        }
        val handle = context.hooks.hook(
                method,
                XposedInterface.Hooker { chain ->
                    if (enabled(context)) {
                        val request = chain.getArgs().getOrNull(1) as? JSONObject
                        val url = request?.optString("url").orEmpty()
                        if (request != null && isUpdateUrl(url)) {
                            try {
                                request.put("url", "")
                                XLog.i(TAG, "已拦截小程序内的升级跳转")
                            } catch (_: Throwable) {
                            }
                        }
                    }
                    chain.proceed()
                },
                "x.mini_base_lib.open_url"
        )
        return if (handle != null) 1 else 0
    }

    private fun isLaunchShape(types: Array<Class<*>>): Boolean {
        if (types.size != LAUNCH_PARAM_COUNT) return false
        if (types[LIB_VERSION_ARG_INDEX] != Integer.TYPE) return false
        return types[QUALITY_SESSION_INDEX].name == QUALITY_SESSION_CLASS
    }

    private fun isPrivateOpenUrl(method: java.lang.reflect.Method): Boolean {
        val types = method.parameterTypes
        return method.returnType == Void.TYPE &&
                types.size == 3 &&
                !types[0].isPrimitive &&
                types[1] == JSONObject::class.java &&
                types[2] == Integer.TYPE &&
                !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                !method.isSynthetic
    }

    private fun isUpdateUrl(url: String): Boolean =
            url == UPDATE_URL_MAIN || url.startsWith("$UPDATE_URL_MAIN/") ||
                    url == UPDATE_URL_BACKUP || url.startsWith("$UPDATE_URL_BACKUP/")

    private fun enabled(context: FeatureContext): Boolean = FeatureSwitch.on(
            context.config,
            XConfig.KEY_FAKE_MINI_PROGRAM_BASE_LIB,
            XConfig.DEFAULT_FAKE_MINI_PROGRAM_BASE_LIB
    )

    private companion object {
        const val TOTAL = 3
        const val SPOOFED_LIB_VERSION = 9999
        const val LAUNCH_PARAM_COUNT = 17
        const val LIB_VERSION_ARG_INDEX = 6
        const val QUALITY_SESSION_INDEX = 7
        const val QUALITY_SESSION_CLASS =
                "com.tencent.mm.plugin.appbrand.report.quality.QualitySession"
        const val ABS_READER = "com.tencent.mm.plugin.appbrand.appcache.AbsReader"
        const val UPDATE_URL_MAIN = "https://support.weixin.qq.com/update"
        const val UPDATE_URL_BACKUP = "https://szsupport.weixin.qq.com/update"
    }
}
