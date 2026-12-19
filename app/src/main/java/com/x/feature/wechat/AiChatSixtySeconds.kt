package com.x.feature.wechat

import java.net.URI

/** 60s API 的一个预置接口模板，基于用户填写的实例地址生成外部接口配置。 */
internal data class AiChatSixtyPreset(
        val id: String,
        val category: String,
        val title: String,
        val summary: String,
        val keywords: String,
        val path: String,
        val field: String = "",
        val limit: Int = 8
) {
    fun toApi(baseUrl: String): AiChatExternalApi = AiChatExternalApi(
            name = title,
            enabled = true,
            keywords = keywords,
            url = AiChatSixtySeconds.apiUrl(baseUrl, path),
            field = field,
            limit = limit
    )
}

/**
 * 60s API（https://60s.okbaike.com/v2）常用端点预设。
 *
 * 大多数端点支持 `encoding=text` 直接返回可读文本；图片端点返回二进制图片；
 * 随机唱歌返回 JSON 内的音频地址，由外部接口自动下载并转换为微信 SILK 语音。
 */
internal object AiChatSixtySeconds {
    const val DEFAULT_BASE = "https://60s.okbaike.com/v2"
    const val DOCS_URL = "https://docs.60s-api.viki.moe"

    val presets: List<AiChatSixtyPreset> = listOf(
            // 资讯
            AiChatSixtyPreset(
                    id = "60s-image", category = "资讯",
                    title = "60秒读懂世界（图片）",
                    summary = "发送当天 60 秒新闻图片",
                    keywords = "60秒|60s|每日60秒|新闻早报|读懂世界|60秒读懂世界",
                    path = "/60s?encoding=image-proxy"
            ),
            AiChatSixtyPreset(
                    id = "60s-text", category = "资讯",
                    title = "60秒读懂世界（文字）",
                    summary = "以文字列表返回当天新闻",
                    keywords = "60秒文字|60秒新闻|60s文字|新闻简报|每日新闻",
                    path = "/60s?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "ai-news", category = "资讯",
                    title = "AI 资讯快报",
                    summary = "前一日 AI、大模型领域资讯",
                    keywords = "AI资讯|AI快报|ai资讯|ai快报|AI新闻",
                    path = "/ai-news?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "it-news", category = "资讯",
                    title = "IT 之家资讯",
                    summary = "实时 IT 资讯，返回 15 条",
                    keywords = "IT资讯|IT之家|it资讯|科技资讯",
                    path = "/it-news?encoding=text&limit=15"
            ),
            AiChatSixtyPreset(
                    id = "today-in-history", category = "资讯",
                    title = "历史上的今天",
                    summary = "百度百科历史上的今天",
                    keywords = "历史上的今天|今日历史|今天历史",
                    path = "/today-in-history?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "bing-image", category = "资讯",
                    title = "必应每日壁纸",
                    summary = "直接发送必应每日壁纸图片",
                    keywords = "必应壁纸|每日壁纸|今日壁纸|壁纸",
                    path = "/bing?encoding=image"
            ),

            // 热搜
            AiChatSixtyPreset(
                    id = "weibo", category = "热搜",
                    title = "微博热搜",
                    summary = "微博实时热搜榜",
                    keywords = "微博热搜|微博热榜|微博榜",
                    path = "/weibo?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "zhihu", category = "热搜",
                    title = "知乎热榜",
                    summary = "知乎实时话题榜",
                    keywords = "知乎热榜|知乎热搜|知乎榜",
                    path = "/zhihu?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "douyin", category = "热搜",
                    title = "抖音热搜",
                    summary = "抖音实时热搜",
                    keywords = "抖音热搜|抖音热榜|抖音榜",
                    path = "/douyin?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "baidu-hot", category = "热搜",
                    title = "百度热搜",
                    summary = "百度实时热搜榜",
                    keywords = "百度热搜|百度热榜|百度榜",
                    path = "/baidu/hot?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "toutiao", category = "热搜",
                    title = "头条热搜",
                    summary = "头条热搜榜",
                    keywords = "头条热搜|头条热榜|今日头条热搜",
                    path = "/toutiao?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "bili", category = "热搜",
                    title = "B 站热搜",
                    summary = "哔哩哔哩热搜",
                    keywords = "B站热搜|B站热榜|哔哩哔哩热搜|b站热搜",
                    path = "/bili?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "quark", category = "热搜",
                    title = "夸克热点",
                    summary = "夸克 7x24 小时热点",
                    keywords = "夸克热点|夸克热搜|夸克榜",
                    path = "/quark?encoding=text"
            ),

            // 查询
            AiChatSixtyPreset(
                    id = "weather", category = "查询",
                    title = "实时天气",
                    summary = "例如「北京天气怎么样」，不写城市则按当前网络位置",
                    keywords = "天气|气温|温度",
                    path = "/weather?query={{query}}&encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "weather-forecast", category = "查询",
                    title = "天气预报",
                    summary = "未来 3 天预报，例如「北京天气预报」",
                    keywords = "天气预报|未来天气|几天天气",
                    path = "/weather/forecast?query={{query}}&days=3&encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "baike", category = "查询",
                    title = "百度百科",
                    summary = "例如「百科 故宫」「故宫百科」",
                    keywords = "百科|百度百科|词条",
                    path = "/baike?word={{query}}&encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "fanyi", category = "查询",
                    title = "在线翻译",
                    summary = "中英互译，也可以写「翻译 hello」",
                    keywords = "翻译|译成|翻译成",
                    path = "/fanyi?text={{query}}&encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "lyric", category = "查询",
                    title = "歌词搜索",
                    summary = "例如「歌词 晴天」",
                    keywords = "歌词|查歌词|搜歌词",
                    path = "/lyric?query={{query}}&encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "fuel-price", category = "查询",
                    title = "今日油价",
                    summary = "可带省份或城市，例如「油价 广东」",
                    keywords = "油价|汽油价格|今日油价",
                    path = "/fuel-price?region={{query}}&encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "gold-price", category = "查询",
                    title = "黄金价格",
                    summary = "今日黄金价格",
                    keywords = "金价|黄金价格|今日金价",
                    path = "/gold-price?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "exchange-rate", category = "查询",
                    title = "货币汇率",
                    summary = "当日货币汇率，默认人民币",
                    keywords = "汇率|货币汇率|今日汇率",
                    path = "/exchange-rate?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "moyu", category = "查询",
                    title = "摸鱼日报",
                    summary = "今天离周末/假期还有多久",
                    keywords = "摸鱼日报|摸鱼|摸鱼日历",
                    path = "/moyu?encoding=text"
            ),

            // 娱乐
            AiChatSixtyPreset(
                    id = "changya", category = "娱乐",
                    title = "随机唱歌",
                    summary = "下载接口返回的音频并发送为微信语音",
                    keywords = "唱歌|唱首歌|唱一个|来首歌|唱呀",
                    path = "/changya",
                    field = "data.audio.url"
            ),
            AiChatSixtyPreset(
                    id = "hitokoto", category = "娱乐",
                    title = "随机一言",
                    summary = "随机语录",
                    keywords = "一言|随机一言|语录",
                    path = "/hitokoto?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "duanzi", category = "娱乐",
                    title = "随机段子",
                    summary = "随机搞笑段子",
                    keywords = "段子|搞笑段子|讲个段子",
                    path = "/duanzi?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "dad-joke", category = "娱乐",
                    title = "随机冷笑话",
                    summary = "随机冷笑话",
                    keywords = "冷笑话|讲个冷笑话",
                    path = "/dad-joke?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "luck", category = "娱乐",
                    title = "今日运势",
                    summary = "随机运势",
                    keywords = "运势|今日运势|抽个运势",
                    path = "/luck?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "answer", category = "娱乐",
                    title = "答案之书",
                    summary = "随机答案之书",
                    keywords = "答案之书|问问答案之书",
                    path = "/answer?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "kfc", category = "娱乐",
                    title = "KFC 文案",
                    summary = "疯狂星期四文案",
                    keywords = "KFC文案|疯狂星期四|肯德基文案|kfc文案",
                    path = "/kfc?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "color", category = "娱乐",
                    title = "随机颜色",
                    summary = "随机颜色与色值",
                    keywords = "随机颜色|颜色",
                    path = "/color/random?encoding=text"
            ),
            AiChatSixtyPreset(
                    id = "qrcode", category = "娱乐",
                    title = "生成二维码",
                    summary = "例如「生成二维码 https://example.com」，直接发送图片",
                    keywords = "二维码|生成二维码",
                    path = "/qrcode?text={{query}}"
            )
    )

    val categories: List<String> = presets.map { it.category }.distinct()

    fun byCategory(category: String): List<AiChatSixtyPreset> = presets.filter { it.category == category }

    /** 规范化 60s API 地址：允许只填域名，自动补 https:// 与 /v2，并去掉末尾斜杠。 */
    fun normalizeBase(raw: String): String {
        var value = raw.trim().ifEmpty { DEFAULT_BASE }
        if (!value.startsWith("http://", true) && !value.startsWith("https://", true)) value = "https://$value"
        val uri = try {
            URI(value)
        } catch (error: Exception) {
            throw IllegalArgumentException("60s API 地址无效", error)
        }
        require(uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) { "60s API 地址无效" }
        require(!uri.host.isNullOrBlank()) { "60s API 地址无效" }
        var path = uri.path.orEmpty().trimEnd('/')
        if (path.isEmpty()) path = "/v2"
        return URI(uri.scheme, uri.userInfo, uri.host, uri.port, path, null, null).toString().trimEnd('/')
    }

    fun apiUrl(baseUrl: String, path: String): String =
            normalizeBase(baseUrl) + "/" + path.trimStart('/')
}
