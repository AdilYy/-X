package com.tencent.mm.ui.chatting.component

/** 输入状态上报方法夹具。 */
class TypingFixture {

    /** 合法的输入状态上报方法。 */
    fun sendTyping(state: Int) {}

    /** 参数类型不符的方法。 */
    fun wrongParam(state: Long) {}

    /** 返回类型不符的方法。 */
    fun wrongReturn(state: Int): Int = 0

    /** 无参方法。 */
    fun noParam() {}

    /** 双参方法。 */
    fun twoParams(first: Int, second: Int) {}

    /** 静态方法夹具。 */
    companion object {

        /** 静态的输入状态上报方法。 */
        @JvmStatic
        fun staticTyping(state: Int) {}
    }
}

/** 抽象方法夹具。 */
abstract class AbstractTypingFixture {

    /** 抽象的输入状态上报方法。 */
    abstract fun abstractTyping(state: Int)
}
