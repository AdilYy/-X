package com.x.ui

/** 更新日志条目，用于设置页更新日志与站点文档同步。 */
internal data class ChangelogEntry(
        val version: String,
        val title: String,
        val summary: String,
        val changes: List<ChangelogItem>
)

internal data class ChangelogItem(
        val title: String,
        val summary: String
)

internal val changelogEntries = listOf(
        ChangelogEntry(
                version = "2.3.0",
                title = "智能对话与群成员动态",
                summary = "优化对话、保活检测与功能浏览。",
                changes = listOf(
                        ChangelogItem("群聊实名", "群聊消息昵称前追加支付打码实名，查不到时显示昵称尾字，按账号缓存。"),
                        ChangelogItem("消息时间", "消息时间固定使用默认 HH:mm:ss 格式、默认样式和头像下方位置，不再提供自定义项。"),
                        ChangelogItem("QQ 去广告与热补丁", "去广告覆盖会话列表广告条、半屏浮层与互动弹窗；新增启动时屏蔽 RFix 热补丁开关，需重启宿主生效。"),
                        ChangelogItem("小程序兼容", "可伪装小程序基础库版本并清空已识别的升级跳转地址，只改匹配的地址。"),
                        ChangelogItem("公众号去水印", "跳过已适配的公众号图片动态水印绘制，原图自带水印不受影响。"),
                        ChangelogItem("自动原图", "大图页按资源名与按钮文案查找「查看原图」入口，翻页继续生效。"),
                        ChangelogItem("微信强保活", "新增 SU Root 授权检测；Root 白名单与 AppOps 命令核对执行结果。"),
                        ChangelogItem("智能对话", "支持 Chat Completions / Responses 和在线获取模型；群聊仅在 @ 当前账号时回复。"),
                        ChangelogItem("Skill", "支持导入文件、ZIP 或从 GitHub 仓库安装 SKILL.md，并按问题检索仓库资料。"),
                        ChangelogItem("外部 API", "智能对话支持配置多个 HTTP 接口，命中关键词时直接请求并返回解析结果，可返回图片、音频或视频并发送到会话。"),
                        ChangelogItem("60s API", "新增 60s API 预设页，可填写实例地址并一键添加天气、60秒新闻图片/文字、热搜、翻译、百科、唱歌语音等端点；支持剥离触发词后的 {{query}} 与 60s 业务错误提示。"),
                        ChangelogItem("语音转码", "接口返回的音频支持 WAV / MP3 等格式解码并转换为微信 SILK 语音，最长 60 秒。"),
                        ChangelogItem("对话体验", "缩短技能上下文，只注入与当前问题相关的技能片段；并行处理不同会话、保序处理同一会话，并显示最近运行结果。"),
                        ChangelogItem("群聊实名", "昵称组件只在绑定到群消息时查找一次，复用视图引用，减少列表滚动时的重复遍历。"),
                        ChangelogItem("功能小标题", "合并细碎类别，按聊天成员、媒体朋友圈、广告小程序、支付红包和工具设备归类。"),
                        ChangelogItem("功能列表", "移除顶部分类栏，保留功能小标题并平铺展示，搜索继续覆盖全部功能。"),
                        ChangelogItem("群成员动态", "修复群成员数据读取问题。")
                )
        ),
        ChangelogEntry(
                version = "2.2.0",
                title = "自动适配与回复设置",
                summary = "更新后自动复查，优化自动回复。",
                changes = listOf(
                        ChangelogItem("自动适配", "宿主更新后自动复查，显示最近检查与通过时间，完整扫描失败时保留可用缓存，首页显示上次适配方式。"),
                        ChangelogItem("运行状态", "首页汇总异常功能，优先列出已开启项，标明未开启项和待重启状态。"),
                        ChangelogItem("设置界面", "功能页固定分类，标题栏可按分组和关键词搜索，统一详情页开关，智能页顶部显示用量总览。"),
                        ChangelogItem("群成员动态", "按群提醒昵称变化和退群，确认变化后提示，本机提示与本人发送可分别选群、编辑模板。"),
                        ChangelogItem("消息时间", "微信和 QQ 消息时间贴近头像，保持头像大小与设定字号，统一短消息留白，减少进入聊天时的闪烁。"),
                        ChangelogItem("朋友圈小尾巴", "支持搜索应用预设和自定义来源，清空名称和应用 ID 后显示「未设置」。"),
                        ChangelogItem("引用复读", "滑动引用后直接显示原生引用内容，松手平滑回位。"),
                        ChangelogItem("自动回复", "群聊按本次发言识别提及，重复问题合并处理，不同成员追问分别回复；连续文字可合并，配文以最后要求为准并按需保留 Markdown，媒体仅按明确要求附带文字。"),
                        ChangelogItem("聊天总结", "使用默认模型时也可由自动回复调用，群友要求总结今天、昨天或最近聊天时默认生成内置总结长图并发送，仅明确只要文字时回复文字。"),
                        ChangelogItem("模型与工具", "显示实际模型并保留多服务选择，支持调整工具上限。按话题筛选背景并接续近期问答，搜索由模型服务按需处理，支持查询后生成媒体和配文。"),
                        ChangelogItem("用量与诊断", "用量卡片总 Token 同样使用 K/M/B 简写，最近失败支持复制。"),
                        ChangelogItem("配置与备份", "备份默认包含明文密钥，覆盖导入失败时恢复原配置。")
                )
        ),
        ChangelogEntry(
                version = "2.1.0",
                title = "回复与总结优化",
                summary = "群聊 @ 触发，总结与回复更自然。",
                changes = listOf(
                        ChangelogItem("群聊 @ 触发", "群聊中复制或手打 @机器人名称 的文字消息也会触发自动回复，普通消息与其他成员的 @ 仍不触发。"),
                        ChangelogItem("聊天总结", "模型输出达到上限时保留已生成内容继续完成，减少长时段总结失败；文字、引用、链接、文件和小程序卡片的文字参与总结，图片、视频、语音、表情等媒体只统计条数；主要话题会附一句概括。"),
                        ChangelogItem("自动回复", "联网搜索与网页读取默认可用，限制搜索结果数量、摘要和网页正文长度，单次回复最多调用 8 轮工具；回复改为聊天口语并清理 Markdown 标记，控制篇幅。"),
                        ChangelogItem("公众号文章", "网页读取支持压缩传输并放宽大页面限制，自动回复可获取公众号卡片文章正文并总结。"),
                        ChangelogItem("发送识别", "音乐卡片与图片、视频作为回复媒体发送时同样标记为模块发送，避免被当作手动回复影响后续队列。"),
                        ChangelogItem("运行效率", "聊天总结按长度均衡分段并流式展示，限流稍等重试，缓存按会话与接口隔离；历史图片超过 8 张时说明省略，多图、联网与只读接口并行，重复工具调用去重，发送前校验范围。"),
                        ChangelogItem("语音与视频生成", "能力路由新增语音生成和视频生成，自动回复可生成语音、视频并随回复发送；限制每轮工具调用和媒体生成次数，补全通用接口工具参数说明与必填校验，工具调用日志脱敏截断；媒体生成成功后只发送媒体，不再附带正文或复述。语音合成只传入用户要求朗读的原文。")
                )
        ),
        ChangelogEntry(
                version = "2.0.0",
                title = "适配 8.0.81",
                summary = "可查看群成员邀请人，步数自动刷新。",
                changes = listOf(
                        ChangelogItem("群成员邀请人", "群成员资料页新增邀请人，与 ID、实名一样把值显示在右侧，点击进入对方主页；默认关闭。"),
                        ChangelogItem("微信步数", "打开页面自动读取手机计步，今日步数卡片在总开关下方，单次增加独立成组。支持自动停止值和静默时段。"),
                        ChangelogItem("自动回复", "限制上下文长度并自动清理失败状态，修复超长记录导致后续无法回复。"),
                        ChangelogItem("功能页", "搜索覆盖全部功能，功能副标题精简为单行，标签支持拖动切换，接口功能可直接进入配置。"),
                        ChangelogItem("设置界面", "统一标签和设置样式，退出后正确恢复宿主系统栏。"),
                        ChangelogItem("智能", "用量卡片和明细同步更新，聊天总结支持查看昨天。"),
                        ChangelogItem("数据管理", "支持清理当前宿主的数据和缓存。")
                )
        ),
        ChangelogEntry(
                version = "1.9.1",
                title = "备份与用量",
                summary = "备份更清晰，用量按天统计。",
                changes = listOf(
                        ChangelogItem("配置备份", "配置、AI 接口和通用接口分开备份，导入导出提示更清晰。"),
                        ChangelogItem("用量明细", "按天查看 Token 用量，点击柱状图查看当天明细。"),
                        ChangelogItem("用量卡片", "最近七天固定展示，数值支持 K/M/B 简写。"),
                        ChangelogItem("界面调整", "无关入口隐藏，关闭功能后相关设置同步置灰，运行详情可展开查看。"),
                        ChangelogItem("用量重置", "清除 AI 缓存时同步清空用量记录。")
                )
        ),
        ChangelogEntry(
                version = "1.9.0",
                title = "看图与联网",
                summary = "自动回复支持看图和联网。",
                changes = listOf(
                        ChangelogItem("看图回复", "自动回复支持读取图片并发送给模型，图片缺失或接口不支持时会提示。"),
                        ChangelogItem("联网搜索", "默认支持搜索和网页读取，结果可继续交给模型处理。"),
                        ChangelogItem("接口能力", "模型列表从服务端读取，支持流式回复、工具调用和图片生成。"),
                        ChangelogItem("通用接口", "自动回复可调用已启用的通用接口，并发送图片、音频、视频和音乐卡片。"),
                        ChangelogItem("接口配置", "简化 AI 和通用接口配置，参数编辑更直观。")
                )
        ),
        ChangelogEntry(
                version = "1.8.3",
                title = "版本与诊断",
                summary = "完善版本信息与诊断提示。",
                changes = listOf(
                        ChangelogItem("版本适配展示", "显示宿主版本、适配状态与功能可用数量。"),
                        ChangelogItem("目标明细增强", "补全目标名称，统一展示唯一性检查结果。"),
                        ChangelogItem("数据操作反馈", "适配与清理任务统一展示进度和完成反馈。"),
                        ChangelogItem("样式与可读性", "收紧窄屏排版，优化状态色彩与长文本。")
                )
        ),
        ChangelogEntry(
                version = "1.8.2",
                title = "适配与缓存",
                summary = "目标改运行时解析，可缓存重查。",
                changes = listOf(
                        ChangelogItem("多宿主适配", "微信与 QQ 使用独立规则，按版本检查目标。"),
                        ChangelogItem("缓存与强制重查", "复用已解析目标，异常时可跳过缓存重新检查。"),
                        ChangelogItem("诊断与降级", "记录目标来源和耗时，失败时停用相关功能。"),
                        ChangelogItem("QQ 配置", "补齐 QQ 功能键，避免导入配置误写。")
                )
        ),
        ChangelogEntry(
                version = "1.8.1",
                title = "通用接口能力",
                summary = "自定义参数、密钥与模板。",
                changes = listOf(
                        ChangelogItem("请求配置", "支持多接口、默认选择、请求方式与自定义参数。"),
                        ChangelogItem("密钥与模板", "敏感参数加密保存，分享模板自动清空密钥。"),
                        ChangelogItem("结果处理", "识别 JSON、文本和 Base64，支持下载与发送。"),
                        ChangelogItem("面板与校验", "输入参数支持校验，运行状态实时展示。")
                )
        ),
        ChangelogEntry(
                version = "1.8.0",
                title = "AI 与交互",
                summary = "多模型、联网与多种发送。",
                changes = listOf(
                        ChangelogItem("模型配置", "支持多服务、多模型、能力路由与连通性测试。"),
                        ChangelogItem("总结增强", "覆盖文字、图片和链接，支持统计与多种输出。"),
                        ChangelogItem("联网工具", "模型可按需搜索和读取网页，失败明确提示。"),
                        ChangelogItem("消息交互", "长按加号总结聊天，自动回复支持多种消息。")
                )
        ),
        ChangelogEntry(
                version = "1.7.4",
                title = "语音条与转发",
                summary = "快捷语音条与收藏转发。",
                changes = listOf(
                        ChangelogItem("快捷语音条", "在聊天页快速生成语音，支持倍速与时长调整。"),
                        ChangelogItem("收藏语音转发", "收藏语音可转发到当前会话。"),
                        ChangelogItem("配置与稳定性", "统一配置访问，完善群聊和语音处理。")
                )
        ),
        ChangelogEntry(
                version = "1.7.3",
                title = "主题与交互",
                summary = "统一主题与设置入口。",
                changes = listOf(
                        ChangelogItem("统一弹窗主题", "模块弹窗跟随设置，支持全面屏后台卡片。"),
                        ChangelogItem("菜单与通知", "加号入口按宿主适配，通知支持查看原文。"),
                        ChangelogItem("设置与统计", "语音、底栏和用量展示更清晰。"),
                        ChangelogItem("数据处理", "缓存读写更稳定，朋友圈筛选范围更明确。")
                )
        ),
        ChangelogEntry(
                version = "1.7.2",
                title = "平板与聊天",
                summary = "完善平板模式与聊天菜单。",
                changes = listOf(
                        ChangelogItem("平板模式", "支持默认开关、强制模式和密度设置。"),
                        ChangelogItem("聊天交互", "优化加号菜单、语音复读与消息复制。"),
                        ChangelogItem("朋友圈", "伪互动和底部详情支持独立配置。"),
                        ChangelogItem("数据与设置", "支持配置导入导出、实名缓存和用量统计。")
                )
        ),
        ChangelogEntry(
                version = "1.7.1",
                title = "界面打磨",
                summary = "优化主题、伪互动与语音。",
                changes = listOf(
                        ChangelogItem("主题与排版", "弹窗和设置页跟随主题，收紧间距。"),
                        ChangelogItem("防撤回", "通知可查看原文，失败信息更明确。"),
                        ChangelogItem("朋友圈互动", "统一选择器，支持随机数量和及时清理。"),
                        ChangelogItem("聊天与语音", "语音可保存，聊天能力控制更完整。")
                )
        ),
        ChangelogEntry(
                version = "1.7.0",
                title = "主题与实名",
                summary = "新增主题、实名与用量统计。",
                changes = listOf(
                        ChangelogItem("主题与界面", "支持明暗主题，设置页使用 Miuix 组件。"),
                        ChangelogItem("语音与聊天", "支持保存语音、消息复制和收款确认。"),
                        ChangelogItem("朋友圈互动", "伪点赞与伪评论支持随机生成和标记。"),
                        ChangelogItem("实名尾注", "资料页可显示实名尾注，结果本地缓存。"),
                        ChangelogItem("运行与数据", "展示运行状态、用量统计与备份清理入口。")
                )
        ),
        ChangelogEntry(
                version = "1.6.0",
                title = "AI 与收款",
                summary = "独立 AI 入口与自动收款。",
                changes = listOf(
                        ChangelogItem("AI 底栏与用量", "集中 AI 配置、开关和用量，增加近七天趋势与输入输出占比。"),
                        ChangelogItem("聊天总结", "支持时间范围、分段整理和图文总结。"),
                        ChangelogItem("自动回复", "按好友或群自动回复，支持上下文和提示词。"),
                        ChangelogItem("红包收款", "支持后台领取红包、确认转账和名单筛选。"),
                        ChangelogItem("消息总结与编辑", "长按总结单条消息，设置改用草稿编辑器。"),
                        ChangelogItem("标签与显示名", "统一标签和好友选择，补全显示名与图标。")
                )
        ),
        ChangelogEntry(
                version = "1.5.2",
                title = "功能分类",
                summary = "按类别查找功能。",
                changes = listOf(
                        ChangelogItem("分类进入", "功能页按聊天、语音、朋友圈、广告和工具分类。"),
                        ChangelogItem("移除分组折叠", "保留卡片、开关和单行摘要，移除折叠记忆。")
                )
        ),
        ChangelogEntry(
                version = "1.5.1",
                title = "界面升级",
                summary = "升级组件，整理功能与图标。",
                changes = listOf(
                        ChangelogItem("升级界面组件", "更新 Miuix，补充模糊、玻璃与弹窗安全区域。"),
                        ChangelogItem("更新图标", "统一导航、功能和设置图标。"),
                        ChangelogItem("调整更新日志", "版本摘要使用单行，展开后阅读完整变化。"),
                        ChangelogItem("整理功能列表", "分组支持展开收起，搜索直接展示匹配功能。")
                )
        ),
        ChangelogEntry(
                version = "1.5.0",
                title = "适配与体验",
                summary = "完善适配、诊断与消息恢复。",
                changes = listOf(
                        ChangelogItem("完善适配与诊断", "支持自动适配、缓存复用和手动重新适配。"),
                        ChangelogItem("优化 QQ 消息与入口", "改善冷启动和连续刷新时的撤回恢复。"),
                        ChangelogItem("整理数据管理", "加入配置导入导出、缓存与本地记录清理。"),
                        ChangelogItem("完善设置界面", "支持功能搜索、主题、悬浮底栏、模糊与侧滑返回。")
                )
        ),
        ChangelogEntry(
                version = "1.4.0",
                title = "实用工具",
                summary = "新增资料、登录和定位工具。",
                changes = listOf(
                        ChangelogItem("资料查询", "显示并复制原始 ID，支持脱敏实名校验。"),
                        ChangelogItem("登录与定位", "加入平板模式、自动登录确认和虚拟定位。"),
                        ChangelogItem("显示与发送工具", "支持指定骰子猜拳、零钱显示和红包详情。"),
                        ChangelogItem("扫码与更新控制", "支持相册扫码伪装和屏蔽热更新补丁。")
                )
        ),
        ChangelogEntry(
                version = "1.3.0",
                title = "广告处理",
                summary = "扩展小程序、公众号与 QQ 去广告。",
                changes = listOf(
                        ChangelogItem("小程序广告", "隐藏开屏和插屏广告，跳过激励视频。"),
                        ChangelogItem("公众号广告", "清理正文、订阅号和推荐列表广告位。"),
                        ChangelogItem("QQ 闪屏广告", "隐藏启动闪屏广告，各类广告独立开关。")
                )
        ),
        ChangelogEntry(
                version = "1.2.0",
                title = "朋友圈增强",
                summary = "保留动态，增强详情与互动。",
                changes = listOf(
                        ChangelogItem("朋友圈防删除", "在本机保留开启后新删除的动态。"),
                        ChangelogItem("底部详情与去广告", "展示完整时间和自定义模板，隐藏信息流广告。"),
                        ChangelogItem("伪集赞与伪评论", "为动态添加虚构点赞和评论，支持单条清理。")
                )
        ),
        ChangelogEntry(
                version = "1.1.0",
                title = "语音与图片",
                summary = "扩展语音、原图与消息编辑。",
                changes = listOf(
                        ChangelogItem("语音转发保存", "支持聊天和收藏语音转发及 MP3 保存。"),
                        ChangelogItem("图片与表情辅助", "支持保存表情、自动勾选和请求原图。"),
                        ChangelogItem("消息编辑", "长按修改正文和引用内容，保存原文备份。"),
                        ChangelogItem("放宽发送限制", "支持通话期间发送语音、播放视频和批量转发。")
                )
        ),
        ChangelogEntry(
                version = "1.0.0",
                title = "基础聊天",
                summary = "加入基础聊天增强与设置。",
                changes = listOf(
                        ChangelogItem("基础消息增强", "支持防撤回、消息时间和长按复读。"),
                        ChangelogItem("聊天隐私设置", "支持隐藏向对方发送的输入状态。"),
                        ChangelogItem("模块设置入口", "提供宿主内设置页、独立开关和启动诊断。")
                )
        )
)
