package com.x.feature.qq

import android.app.Activity
import android.view.View
import com.x.config.XConfig
import com.x.core.Reflect
import com.x.core.XLog
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.wechat.FeatureSwitch
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.lang.reflect.Modifier

private const val TAG = "X/QqRemoveAd"

/** QQ 去广告与弹窗：广告条、闪屏、半屏浮层、互动弹窗与天枢广告应答。 */
class QqSplashAdFeature : Feature {

    /** 功能元数据。 */
    override val spec = QqFeatures.SPLASH_AD

    /** 安装各条广告链，单条失配不影响其它链。 */
    override fun install(context: FeatureContext) {
        val loader = context.loader
        val counts = linkedMapOf(
                "广告条刷新" to attempt { hookBanner(context, loader) },
                "广告条视图" to attempt { hookZeroArgView(context, loader, CLS_BANNER_MANAGER) },
                "闪屏视图" to attempt { hookZeroArgView(context, loader, CLS_IMMERSION_MANAGER) },
                "半屏浮层" to attempt { hookHalfLayer(context, loader) },
                "春节互动弹窗" to attempt { hookFragmentPop(context, loader, CLS_SPRING_POP) },
                "PAG 彩蛋弹窗" to attempt { hookFragmentPop(context, loader, CLS_PAG_POP) },
                "天枢广告应答" to attempt { hookTianShuParse(context, loader) },
                "天枢广告请求" to attempt { hookTianShuEnable(context, loader) }
        )
        val installed = counts.values.sum()
        XLog.i(TAG, "广告/弹窗 Hook：" + counts.entries.joinToString { "${it.key}=${it.value}" })
        if (installed == 0) XLog.w(TAG, "广告与弹窗入口全部未命中")
        val missing = counts.filterValues { it == 0 }.keys
        if (missing.isNotEmpty()) XLog.w(TAG, "未命中的广告入口：${missing.joinToString()}")
    }

    /** 单条广告链失败时继续其它链。 */
    private inline fun attempt(action: () -> Int): Int = try {
        action()
    } catch (t: Throwable) {
        XLog.w(TAG, "广告 Hook 探测异常：${t.javaClass.simpleName}: ${t.message}")
        0
    }

    /** 广告条刷新：`updateBanner` 两参 void 跳过。 */
    private fun hookBanner(context: FeatureContext, loader: ClassLoader): Int {
        val type = Reflect.classOf(CLS_BANNER_PROCESSOR, loader) ?: return 0
        val candidates = methodsOf(type).filter {
            it.name == "updateBanner" && it.parameterCount == 2 && it.returnType == Void.TYPE &&
                    concreteInstance(it)
        }.ifEmpty {
            methodsOf(type).filter {
                it.parameterCount == 2 && it.returnType == Void.TYPE && concreteInstance(it)
            }
        }
        return hookUnique(context, candidates, "$ID#banner")
    }

    /** 零参返回 View 的方法：返回 null 即没有可展示的广告视图。 */
    private fun hookZeroArgView(context: FeatureContext, loader: ClassLoader, className: String): Int {
        val type = Reflect.classOf(className, loader) ?: return 0
        val candidates = methodsOf(type).filter {
            it.parameterCount == 0 && View::class.java.isAssignableFrom(it.returnType) &&
                    concreteInstance(it)
        }
        return hookUnique(context, candidates, "$ID#$className")
    }

    /** 半屏浮层：静态三参（Activity、GrowHalfLayerInfo、boolean）、返回 void。 */
    private fun hookHalfLayer(context: FeatureContext, loader: ClassLoader): Int {
        val type = Reflect.classOf(CLS_GROW_HALF_LAYER, loader) ?: return 0
        val candidates = methodsOf(type).filter {
            it.parameterCount == 3 && it.returnType == Void.TYPE &&
                    Modifier.isStatic(it.modifiers) && !it.isSynthetic && !it.isBridge &&
                    it.parameterTypes[0] == Activity::class.java &&
                    it.parameterTypes[1].name == CLS_GROW_HALF_LAYER_INFO &&
                    it.parameterTypes[2] == java.lang.Boolean.TYPE
        }
        return hookUnique(context, candidates, "$ID#halflayer")
    }

    /** 互动 / 彩蛋弹窗：首参 Fragment、四参、返回 void。 */
    private fun hookFragmentPop(context: FeatureContext, loader: ClassLoader, className: String): Int {
        val type = Reflect.classOf(className, loader) ?: return 0
        val candidates = methodsOf(type).filter {
            it.parameterCount == 4 && it.returnType == Void.TYPE && concreteInstance(it) &&
                    it.parameterTypes[0].name == CLS_FRAGMENT
        }
        return hookUnique(context, candidates, "$ID#$className")
    }

    /** 天枢广告应答：返回空 Map，清掉本次下发的广告数据。 */
    private fun hookTianShuParse(context: FeatureContext, loader: ClassLoader): Int {
        val type = Reflect.classOf(CLS_TIANSHU, loader) ?: return 0
        val candidates = methodsOf(type).filter {
            it.name == "parseGetAdsRsp" && it.parameterCount == 2 &&
                    Map::class.java.isAssignableFrom(it.returnType) && concreteInstance(it)
        }
        val method = candidates.singleOrNull() ?: return 0
        val empty = emptyMapOf(method.returnType) ?: return 0
        val handle = context.hooks.hook(
                method,
                XposedInterface.Hooker { chain ->
                    if (enabled(context)) empty else chain.proceed()
                },
                "$ID#tianshuParse"
        )
        return if (handle != null) 1 else 0
    }

    /** 天枢广告请求开关：返回 false 不再请求广告。 */
    private fun hookTianShuEnable(context: FeatureContext, loader: ClassLoader): Int {
        val type = Reflect.classOf(CLS_TIANSHU, loader) ?: return 0
        val candidates = methodsOf(type).filter {
            it.name == "isRequestEnable" && it.parameterCount == 1 &&
                    it.parameterTypes[0] == Integer.TYPE &&
                    it.returnType == Boolean::class.javaPrimitiveType && concreteInstance(it)
        }
        val method = candidates.singleOrNull() ?: return 0
        val handle = context.hooks.hook(
                method,
                XposedInterface.Hooker { chain ->
                    if (enabled(context)) false else chain.proceed()
                },
                "$ID#tianshuEnable"
        )
        return if (handle != null) 1 else 0
    }

    /** 唯一候选才安装，命中时跳过原方法（返回 null）。 */
    private fun hookUnique(context: FeatureContext, candidates: List<Method>, idPrefix: String): Int {
        val usable = candidates.distinct().filter { !Modifier.isAbstract(it.modifiers) }
        val method = usable.singleOrNull() ?: run {
            if (usable.isNotEmpty()) XLog.w(TAG, "候选 ${usable.size} 个，形状不唯一跳过：$idPrefix")
            return 0
        }
        val handle = context.hooks.hook(
                method,
                XposedInterface.Hooker { chain ->
                    if (enabled(context)) null else chain.proceed()
                },
                "$idPrefix#${method.name}"
        )
        if (handle != null) {
            XLog.i(TAG, "已接管广告入口：${method.declaringClass.simpleName}#${method.name}")
        }
        return if (handle != null) 1 else 0
    }

    /** 广告开关：总开关与去广告开关同时打开。 */
    private fun enabled(context: FeatureContext): Boolean = FeatureSwitch.on(
            context.config,
            XConfig.KEY_QQ_SPLASH_AD,
            spec.defaultEnabled
    )

    private fun methodsOf(type: Class<*>): List<Method> = Reflect.allMethods(type)

    private fun concreteInstance(method: Method): Boolean =
            !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
                    !method.isSynthetic && !method.isBridge

    /** 为 Map 返回类型造一个空实例。 */
    private fun emptyMapOf(type: Class<*>): Any? {
        if (type.isInterface) return LinkedHashMap<Any?, Any?>()
        return try {
            val constructor = type.getDeclaredConstructor()
            constructor.isAccessible = true
            constructor.newInstance()
        } catch (_: Throwable) {
            null
        }
    }

    private companion object {
        const val ID = "qq_remove_ad"

        const val CLS_BANNER_PROCESSOR =
                "com.tencent.mobileqq.activity.recent.bannerprocessor.VasADBannerProcessor"
        const val CLS_IMMERSION_MANAGER =
                "cooperation.vip.qqbanner.manager.VasADImmersionBannerManager"
        const val CLS_BANNER_MANAGER = "cooperation.vip.qqbanner.manager.VasADBannerManager"
        const val CLS_GROW_HALF_LAYER = "cooperation.vip.ad.GrowHalfLayerHelper"
        const val CLS_GROW_HALF_LAYER_INFO = "cooperation.vip.ad.GrowHalfLayerInfo"
        const val CLS_SPRING_POP = "com.tencent.mobileqq.springhb.interactive.ui.InteractivePopManager"
        const val CLS_PAG_POP = "com.tencent.mobileqq.aio.animation.pag.PagEasterEggPopManager"
        const val CLS_TIANSHU = "cooperation.vip.tianshu.TianShuManager"
        const val CLS_FRAGMENT = "androidx.fragment.app.Fragment"
    }
}
