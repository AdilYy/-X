package com.x.feature.wechat

import android.content.Context
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec

/** 朋友圈伪评论：和伪集赞共享同一套菜单钩子与 SnsObject 注入逻辑。 */
class SnsFakeCommentFeature : Feature {

    override val spec: FeatureSpec = FeatureRegistry.find("fake_sns_comment")!!

    override fun install(context: FeatureContext) {
        SnsFakeSupport.install(context)
    }

    companion object {

        /**
         * 设置页「清空」：删掉所有动态上的伪评论，伪点赞不受影响。
         *
         * @return 清掉的动态条数；-1 表示存储层未就绪（先进一次朋友圈再试）
         */
        fun clearAll(context: Context?): Int = SnsFakeSupport.clearAll(context, false, true)

        /** 账本里当前的伪评论总条数，设置页那一行显示它。 */
        fun count(context: Context?): Int = SnsFakeStore.total(context, false)
    }
}
