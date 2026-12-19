package com.x.feature.wechat

import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** 60s 常用查询的结果缓存，避免每次聊天都打上游。 */
internal object SixtySecondsService {
    private const val CACHE_MILLIS = 300_000L
    private val cache = ConcurrentHashMap<String, Entry>()
    private data class Entry(val value: JSONObject, val expiresAt: Long)

    fun hasQuery(text: String): Boolean = route(text) != null

    fun query(text: String, baseUrl: String = SixtySecondsApi.DEFAULT_BASE): String? {
        val route = route(text) ?: return null
        if (route.binary) return "接口地址：${SixtySecondsApi.base(baseUrl)}${route.path}${route.params.entries.joinToString(
                prefix = if (route.params.isEmpty()) "" else "?", separator = "&") { entry ->
            "${URLEncoder.encode(entry.key, Charsets.UTF_8.name())}=${URLEncoder.encode(entry.value, Charsets.UTF_8.name())}"
        }}"
        cache[route.key]?.takeIf { it.expiresAt > System.currentTimeMillis() }?.value?.let(::render)?.let { return it }
        return runCatching { SixtySecondsApi.request(route.path, route.params, baseUrl, route.method, route.body) }
                .getOrNull()?.also { body ->
                    cache[route.key] = Entry(body, System.currentTimeMillis() + CACHE_MILLIS)
                }?.let(::render)
    }

    fun clearCache() = cache.clear()

    private data class Route(val key: String, val path: String, val params: Map<String, String>,
                             val method: String = "GET", val body: JSONObject? = null, val binary: Boolean = false)

    private fun route(text: String): Route? = when {
        text.contains("天气", true) -> {
            val location = location(text)
            if (location.isBlank()) null else {
                val forecast = text.contains("预报") || text.contains("未来") || text.contains("明天") || text.contains("后天")
                Route("weather_${if (forecast) "forecast" else "now"}_$location",
                        if (forecast) "/weather/forecast" else "/weather/realtime", mapOf("query" to location))
            }
        }
        text.contains("汇率", true) -> {
            val pair = Regex("(美元|人民币|欧元|日元|英镑|港币|美元|USD|CNY|EUR|JPY|GBP|HKD)\\s*(?:兑|对|到|换)\\s*(美元|人民币|欧元|日元|英镑|港币|USD|CNY|EUR|JPY|GBP|HKD)").find(text)
            val from = pair?.groupValues?.getOrNull(1)?.let(::currencyCode) ?: "USD"
            val to = pair?.groupValues?.getOrNull(2)?.let(::currencyCode) ?: "CNY"
            route("exchange", "/exchange-rate", mapOf("from" to from, "to" to to))
        }
        text.contains("金价", true) || text.contains("黄金价格", true) -> route("gold", "/gold-price", emptyMap())
        text.contains("油价", true) || text.contains("汽油", true) || text.contains("柴油", true) ->
            route("fuel", "/fuel-price", mapOf("province" to province(text)))
        text.contains("农历", true) -> route("lunar", "/lunar", emptyMap())
        text.contains("历史上的今天", true) -> route("history", "/today-in-history", emptyMap())
        text.contains("百科", true) -> {
            val keyword = text.substringAfter("百科").take(32).trim().ifBlank { "查询" }
            Route("baike_$keyword", "/baike", mapOf("keyword" to keyword))
        }
        text.contains("翻译", true) -> {
            val value = text.removePrefix("翻译").removeSuffix("成中文").removeSuffix("到中文")
                    .replace("为中文", "").replace("成英文", "").replace("为英文", "").trim().take(256)
            if (value.isBlank()) null else Route("fanyi_${value.hashCode()}", "/fanyi", emptyMap(), "POST",
                JSONObject().put("text", value).put("from", "auto").put("to", if (text.contains("英文")) "en" else "zh"))
        }
        text.contains("热搜", true) || text.contains("热榜", true) -> hotRoute(text)
        text.contains("60秒") || text.contains("读懂世界") || text.contains("今日新闻", true) ||
                text.contains("今天新闻", true) || text.contains("新闻", true) -> route("60s", "/60s", emptyMap())
        text.contains("电影票房", true) || text.contains("票房", true) ->
            route("maoyan", "/maoyan/realtime/movie", emptyMap())
        text.contains("歌词", true) -> {
            val keyword = text.substringAfter("歌词").take(64).trim().ifBlank { "歌曲" }
            Route("lyric_${keyword.hashCode()}", "/lyric", emptyMap(), "POST", JSONObject().put("keyword", keyword))
        }
        text.contains("电视剧", true) && text.contains("收视", true) -> route("tv", "/maoyan/realtime/tv", emptyMap())
        text.contains("网剧", true) || text.contains("网剧排行", true) -> route("web", "/maoyan/realtime/web", emptyMap())
        text.contains("网易云", true) || text.contains("音乐榜", true) || text.contains("什么歌最火", true) ->
            route("music", "/ncm-rank/3778678", emptyMap())
        text.contains("IP", true) && Regex("(?:\\d{1,3}\\.){3}\\d{1,3}").find(text) != null -> {
            val ip = Regex("(?:\\d{1,3}\\.){3}\\d{1,3}").find(text)!!.value
            Route("ip_$ip", "/ip", mapOf("ip" to ip))
        }
        text.contains("段子", true) || text.contains("笑话", true) -> route("duanzi", "/duanzi", emptyMap())
        text.contains("一言", true) || text.contains("名句", true) || text.contains("句子", true) ->
            route("hitokoto", "/hitokoto", emptyMap())
        text.contains("运势", true) -> route("luck", "/luck", emptyMap())
        text.contains("疯狂星期四", true) || text.contains("肯德基", true) || text.contains("KFC", true) ->
            route("kfc", "/kfc", emptyMap())
        text.contains("老爸笑话", true) || text.contains("英文笑话", true) -> route("dad", "/dad-joke", emptyMap())
        text.contains("摸鱼日历", true) -> Route("moyu", "/moyu", emptyMap(), binary = true)
        text.contains("元素", true) && (text.contains("化学") || text.contains("原子")) -> {
            val value = text.replace(Regex(".*(?:元素|查询|查一下)"), "").trim().take(32).ifBlank { "H" }
            route("chemical_$value", "/chemical", mapOf("query" to value))
        }
        text.contains("哈希", true) || text.contains("MD5", true) || text.contains("SHA256", true) -> {
            val value = text.substringAfter(':', text.substringAfter('：', "")).trim().take(512)
            if (value.isBlank()) null else Route("hash_${value.hashCode()}", "/hash", emptyMap(), "POST",
                JSONObject().put("text", value).put("algorithm", when {
                    text.contains("SHA512", true) -> "sha512"
                    text.contains("SHA1", true) -> "sha1"
                    text.contains("SHA256", true) -> "sha256"
                    else -> "md5"
                }))
        }
        text.contains("二维码", true) -> {
            val value = Regex("https?://\\S+").find(text)?.value ?: text.substringAfter("二维码").trim()
            if (value.isBlank()) null else Route("qrcode_${value.hashCode()}", "/qrcode",
                mapOf("text" to value, "size" to "300"), binary = true)
        }
        text.contains("whois", true) || text.contains("域名注册", true) -> {
            val domain = Regex("(?:[A-Za-z0-9-]+\\.)+[A-Za-z]{2,}").find(text)?.value ?: return null
            route("whois_$domain", "/whois", mapOf("domain" to domain))
        }
        text.contains("网页信息", true) || text.contains("链接预览", true) -> {
            val url = Regex("https?://\\S+").find(text)?.value ?: return null
            Route("og_${url.hashCode()}", "/og", emptyMap(), "POST", JSONObject().put("url", url))
        }
        text.contains("密码", true) -> route("password", "/password", mapOf("length" to "16",
            "numbers" to "true", "lowercase" to "true", "uppercase" to "true", "symbols" to "true"))
        else -> null
    }

    private fun hotRoute(text: String): Route? = when {
        text.contains("微博", true) -> route("weibo", "/weibo", emptyMap())
        text.contains("知乎", true) -> route("zhihu", "/zhihu", emptyMap())
        text.contains("百度", true) -> route("baidu", "/baidu/hot", emptyMap())
        text.contains("抖音", true) -> route("douyin", "/douyin", emptyMap())
        text.contains("b站", true) || text.contains("哔哩", true) -> route("bili", "/bili", emptyMap())
        else -> route("hot_all", "/weibo", emptyMap())
    }

    private fun route(key: String, path: String, params: Map<String, String>): Route =
            Route("$key${params}", path, params)

    private fun currencyCode(value: String): String = when (value.uppercase()) {
        "美元", "USD" -> "USD"
        "人民币", "CNY" -> "CNY"
        "欧元", "EUR" -> "EUR"
        "日元", "JPY" -> "JPY"
        "英镑", "GBP" -> "GBP"
        "港币", "HKD" -> "HKD"
        else -> value.uppercase()
    }

    private fun location(text: String): String {
        val known = listOf("北京", "上海", "广州", "深圳", "杭州", "成都", "武汉", "南京", "西安",
                "重庆", "天津", "苏州", "长沙", "青岛", "郑州", "合肥", "福州", "昆明", "沈阳")
        val cleaned = text.replace(Regex("今天|明天|后天|现在|实时|天气|预报|空气质量|温度|怎么样|如何|会下雨吗|查一下|查询|请问|吗|的"), "")
                .replace(Regex("[^\\p{IsHan}]+"), "").take(12).trim()
        return known.firstOrNull { text.contains(it, true) } ?: cleaned.takeIf { it.length >= 2 }.orEmpty()
    }

    private fun province(text: String): String = listOf("北京", "上海", "广东", "江苏", "浙江", "四川",
            "山东", "河北", "河南", "湖北").firstOrNull { text.contains(it, true) } ?: "全国"

    internal fun render(body: JSONObject): String {
        val data = body.optJSONObject("data") ?: return body.optString("message").ifBlank { "60s 未返回数据" }
        return try {
            when {
                data.has("news") && !data.has("forecast") -> buildString {
                    append(data.optString("date")).append(" ")
                    append(data.optString("day_of_week").ifBlank { "" })
                    append("\n")
                    SixtySecondsApi.textList(data, listOf("news")).take(8).forEachIndexed { index, item ->
                        append(index + 1).append(". ").append(item).append("\n")
                    }
                    data.optString("tip").takeIf(String::isNotBlank)?.let { append("\n微语：").append(it) }
                }
                data.has("forecast") -> forecast(data)
                data.has("ip") -> "${data.optString("ip")}：${data.optString("country")}" +
                        " ${data.optString("isp")} ${data.optString("location")}"
                data.has("location") -> weather(data)
                data.has("from") -> "1 ${data.optString("from")} = ${data.optString("rate")} ${data.optString("to")}"
                data.has("国际金价") -> "国际金价：${data.optString("国际金价")}；国内金价：${data.optString("国内金价")}"
                data.has("province") -> "${data.optString("province")}油价：92号 ${data.optString("92号汽油")}，" +
                        "95号 ${data.optString("95号汽油")}，0号柴油 ${data.optString("0号柴油")}"
                data.has("solar_date") -> "公历 ${data.optString("solar_date")}，农历 ${data.optString("lunar_date")}" +
                        "，生肖 ${data.optString("zodiac")}"
                data.has("events") -> "历史上的今天：\n" + SixtySecondsApi.mapList(data, listOf("events"))
                        .take(5).joinToString("\n") { event ->
                            "${event.optString("year")}年：${event.optString("title")}"
                        }
                data.has("title") && data.has("summary") -> "${data.optString("title")}\n${data.optString("summary")}"
                data.has("result") -> data.optString("result")
                data.has("hash") -> "${data.optString("algorithm").uppercase()}：${data.optString("hash")}"
                data.has("registrar") -> "域名：${data.optString("domain")}；注册商：${data.optString("registrar")}；到期：${data.optString("expiration_date")}"
                data.has("setup") -> "${data.optString("setup")}\n${data.optString("punchline")}"
                data.has("text") && data.has("strength") -> "密码：${data.optString("text")}（${data.optString("strength")}）"
                data.has("lyrics") -> "${data.optString("song")} - ${data.optString("artist")}\n${data.optString("lyrics")}"
                data.has("songs") -> SixtySecondsApi.mapList(data, listOf("songs")).take(10)
                        .mapIndexed { index, song -> "${index + 1}. ${song.optString("name")} - ${song.optString("artist")}" }
                        .joinToString("\n")
                data.has("text") -> data.optString("text")
                data.has("name") && data.has("symbol") -> "${data.optString("name")}（${data.optString("symbol")}），原子序数 ${data.optString("atomic_number")}，${data.optString("category")}"
                data.has("data") -> SixtySecondsApi.mapList(data, listOf("data")).take(8).joinToString("\n") { item ->
                    val title = item.optString("title").ifBlank { item.optString("name") }
                    val detail = item.optString("热度").ifBlank { item.optString("box_office") }
                            .ifBlank { item.optString("rating") }
                    if (detail.isBlank()) title else "$title（$detail）"
                }
                data.has("song") -> "${data.optString("song")} - ${data.optString("artist")}\n${data.optString("lyrics")}"
                data.has("password") -> data.optString("password")
                data.has("总运势") -> "今日运势：${data.optString("总运势")}；幸运色 ${data.optString("幸运颜色")}；" +
                        "幸运数字 ${data.optString("幸运数字")}"
                data.has("content") -> data.optString("content")
                data.has("hitokoto") -> "${data.optString("hitokoto")} —— ${data.optString("from")}"
                else -> data.toString().take(600)
            }.trim().ifBlank { "60s 未返回有效内容" }
        } catch (_: Exception) { "60s 返回内容暂无法解析" }
    }

    private fun weather(data: JSONObject): String {
        val location = data.optJSONObject("location")?.optString("name")?.ifBlank { "" } ?: ""
        val weather = data.optJSONObject("weather") ?: JSONObject()
        val quality = data.optJSONObject("air_quality") ?: JSONObject()
        val text = "${location}：${weather.optString("condition")}，${weather.optString("temperature")}°C，" +
                "湿度 ${weather.optString("humidity")}%，${weather.optString("wind_direction")} " +
                "${weather.optString("wind_power")}，空气质量 ${quality.optString("quality")}"
        return text.ifBlank { "天气查询暂无结果" }
    }

    private fun forecast(data: JSONObject): String = buildString {
        append(data.optString("location")).append("天气预报：\n")
        SixtySecondsApi.mapList(data, listOf("forecast")).take(5).forEach { day ->
            append(day.optString("date")).append(' ')
                    .append(day.optString("weather")).append(' ')
                    .append(day.optString("temp_low")).append('~').append(day.optString("temp_high"))
                    .append("°C ").append(day.optString("wind")).append('\n')
        }
    }.trim()
}
