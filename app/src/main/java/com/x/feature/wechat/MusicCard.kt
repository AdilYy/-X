package com.x.feature.wechat

import android.content.Context
import com.x.api.ApiCard
import com.x.core.XLog
import com.x.host.SelfAccount

/** 微信音乐卡片：拼 appmsg XML 后走宿主应用消息入口发送。 */
internal object MusicCard {

    /** 发送音乐卡片，返回微信是否受理。 */
    fun send(context: Context?, talker: String, card: ApiCard): Boolean {
        if (context == null || talker.isBlank()) return false
        if (card.title.isBlank()) return false
        XLog.i(TAG, "卡片字段：标题「${card.title}」歌手「${card.singer}」时长「${card.durationMs}」" +
                "播放「${card.playUrl.take(60)}」跳转「${card.pageUrl.take(80)}」封面「${card.coverUrl.take(80)}」")
        return try {
            val app = context.applicationContext ?: context
            val send = QuoteReplay.sender(app.classLoader)
                    ?: throw IllegalStateException("未找到应用消息发送入口")
            val appMsg = QuoteReplay.parse(send.parameterTypes[0], xml(app, card))
                    ?: throw IllegalStateException("音乐卡片 XML 解析失败")
            val args = QuoteReplay.arguments(send, appMsg, talker, "X_music_" + System.currentTimeMillis())
            val result = send.invoke(null, *args) as? android.util.Pair<*, *>
                    ?: throw IllegalStateException("微信未返回发送结果")
            val code = (result.first as? Number)?.toInt() ?: -1
            XLog.i(TAG, "音乐卡片返回：返回码 $code，本地消息号 ${result.second}")
            code == 0
        } catch (error: Throwable) {
            XLog.e(TAG, "音乐卡片发送失败", error)
            false
        }
    }

    /** type 3 为音乐卡片，字段名与顺序沿用 QQ 音乐分享到微信时的 appmsg 结构。 */
    private fun xml(context: Context, card: ApiCard): String = buildString {
        val link = card.pageUrl.ifBlank { card.playUrl }
        append("<msg><appmsg appid=\"").append(APP_ID).append("\" sdkver=\"0\">")
        append("<title>").append(esc(card.title)).append("</title>")
        append("<des>").append(esc(card.singer)).append("</des>")
        append("<action>view</action>")
        append("<type>3</type>")
        append("<showtype>0</showtype>")
        append("<content></content>")
        append("<url>").append(esc(link)).append("</url>")
        append("<lowurl>").append(esc(link)).append("</lowurl>")
        append("<dataurl>").append(esc(card.playUrl)).append("</dataurl>")
        append("<lowdataurl>").append(esc(card.playUrl)).append("</lowdataurl>")
        append("<songlyric>").append(esc(card.lyric.take(LYRIC_MAX))).append("</songlyric>")
        append("<songalbumurl>").append(esc(card.coverUrl)).append("</songalbumurl>")
        append("<thumburl>").append(esc(card.coverUrl)).append("</thumburl>")
        if (card.durationMs > 0) append("<musiclength>").append(card.durationMs).append("</musiclength>")
        append("<appattach><totallen>0</totallen><attachid></attachid><fileext></fileext></appattach>")
        append("<extinfo></extinfo>")
        append("<sourcedisplayname>QQ音乐</sourcedisplayname>")
        append("<appid>").append(APP_ID).append("</appid><sdkver>0</sdkver>")
        append("</appmsg>")
        append("<fromusername>").append(esc(SelfAccount.wxid(context))).append("</fromusername>")
        append("<scene>0</scene>")
        append("<appinfo><version>1</version><appname></appname></appinfo>")
        append("</msg>")
    }

    private fun esc(value: String): String = value
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private const val TAG = "X/MUSIC"
    private const val APP_ID = "wx485a97c844086dc9"
    private const val LYRIC_MAX = 800
}
