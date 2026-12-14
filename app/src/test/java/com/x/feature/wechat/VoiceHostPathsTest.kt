package com.x.feature.wechat

import com.x.adapt.wechat.WeChatSymbols
import org.junit.Assert.*
import org.junit.Test

class VoiceHostPathsTest {
    class Context
    class Paths {
        val calls = mutableListOf<String>()
        fun hk(context: Context, name: String, flag: Boolean): String {
            calls.add("source:$name:$flag")
            return "source/$name"
        }
        fun hk(a: Int, b: String, c: Boolean): String = error("wrong overload")
        fun ik(context: Context, name: String, first: Boolean, second: Boolean): String {
            calls.add("target:$name:$first:$second")
            return "target/$name"
        }
    }

    @Test fun `保存和发送共用精确签名的路径解析且保留标志`() {
        WeChatSymbols.bind(3220L)
        val host = Paths()
        val paths = VoicePathSupport.HostPaths(host, Context(), Paths::class.java, Context::class.java)
        assertEquals("source/voice", paths.source("voice"))
        assertEquals("target/new", paths.target("new"))
        assertEquals(listOf("source:voice:false", "target:new:false:true"), host.calls)
    }
}
