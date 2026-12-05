package com.x.feature.wechat

import android.content.Context
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec

/** 朋友圈伪集赞：菜单项与伪评论共用 [SnsFakeSupport] 的钩子，只有开关和点击动作分开。 */
class SnsFakeLikeFeature : Feature {

    override val spec: FeatureSpec = FeatureRegistry.find("fake_sns_like")!!

    override fun install(context: FeatureContext) {
        SnsFakeSupport.install(context)
    }

    companion object {

        /**
         * 设置页「清空」：删掉所有动态上的伪点赞，伪评论不受影响。
         *
         * @return 清掉的动态条数；-1 表示存储层未就绪（先进一次朋友圈再试）
         */
        fun clearAll(context: Context?): Int = SnsFakeSupport.clearAll(context, true, false)

        /** 账本里当前的伪点赞总条数，设置页那一行显示它。 */
        fun count(context: Context?): Int = SnsFakeStore.total(context, true)
    }
}
