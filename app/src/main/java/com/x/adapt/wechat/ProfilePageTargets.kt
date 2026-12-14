package com.x.adapt.wechat

/** 微信资料页行容器的宿主结构（随版本在适配层调整）。 */
object ProfilePageTargets {

    /** key 字段。 */
    const val KEY_FIELD = "q"

    /** 标题字段。 */
    const val TITLE_FIELD = "h"

    /** 右侧值字段。 */
    const val SUMMARY_FIELD = "m"

    /** 行顺序表字段，元素是 key，界面按它的顺序渲染。 */
    const val ORDER_FIELD = "e"

    /** 按序插入一行并刷新界面的方法名。 */
    const val INSERT_METHOD = "d"

    /** 删除一行的方法名。 */
    const val REMOVE_METHOD = "u"

    /** 按顺序表重建行并刷新界面的方法名。 */
    const val REFRESH_METHOD = "q"

    /** 写 key 的方法名，按优先级。 */
    val KEY_SETTERS = listOf("H", "setKey", "C")

    /** 写标题的方法名，按优先级。 */
    val TITLE_SETTERS = listOf("N", "setTitle", "L")

    /** 写右侧值的方法名，按优先级。 */
    val SUMMARY_SETTERS = listOf("setSummary", "R")
}
