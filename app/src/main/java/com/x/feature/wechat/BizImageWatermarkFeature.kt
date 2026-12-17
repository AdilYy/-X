package com.x.feature.wechat

import android.content.Context
import android.graphics.Bitmap
import com.x.config.XConfig
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Modifier

private const val TAG = "X/BizWatermark"

/** 公众号图片去水印：动态水印绘制入口直接返回原图。 */
class BizImageWatermarkFeature : Feature {

    /** 功能元数据。 */
    override val spec: FeatureSpec = FeatureRegistry.find("wechat_biz_image_watermark")!!

    /** 安装水印绘制钩子。 */
    override fun install(context: FeatureContext) {
        val draw = context.target("biz_watermark_draw") ?: run {
            XLog.w(TAG, "水印绘制目标未解析")
            return
        }
        if (!isWatermarkDrawer(draw)) {
            XLog.w(TAG, "水印绘制签名不符：$draw")
            XDiagnostics.recordFeatureIssue(
                    context.diagnostics, spec.id, "水印绘制签名不符", required = true
            )
            return
        }
        val handle = context.hooks.hook(
                draw,
                XposedInterface.Hooker { chain ->
                    if (!FeatureSwitch.on(context.config, XConfig.KEY_BIZ_IMAGE_WATERMARK,
                                    XConfig.DEFAULT_BIZ_IMAGE_WATERMARK)) {
                        chain.proceed()
                    } else {
                        val source = chain.getArgs().getOrNull(1) as? Bitmap
                        if (source == null) {
                            chain.proceed()
                        } else {
                            XDiagnostics.hit(context.diagnostics, spec.id)
                            source
                        }
                    }
                },
                "x.biz_watermark.draw"
        )
        if (handle == null) {
            XLog.w(TAG, "水印绘制 Hook 安装失败")
            return
        }
        XLog.i(TAG, "公众号图片水印绘制已接管：${draw.declaringClass.name}#${draw.name}")
    }

    private fun isWatermarkDrawer(method: java.lang.reflect.Method): Boolean {
        val types = method.parameterTypes
        return method.returnType == Bitmap::class.java &&
                types.size == 4 &&
                types[0] == Context::class.java &&
                types[1] == Bitmap::class.java &&
                !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isStatic(method.modifiers)
    }
}
