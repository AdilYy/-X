package com.x.ui

internal data class ChangelogItem(
        val title: String,
        val summary: String
)

internal data class ChangelogEntry(
        val version: String,
        val title: String,
        val summary: String,
        val changes: List<ChangelogItem>
)

internal val changelogEntries = listOf(
        ChangelogEntry(
                version = "1.6.0",
                title = "AI 助手与自动收款",
                summary = "独立 AI 底栏入口，完善收款统计与总结体验。",
                changes = listOf(
                        ChangelogItem("AI 底栏与用量", "AI 接口配置、功能开关与用量总览集中到独立底栏页；用量卡片左侧总 Token，右侧近七天柱形并标注星期，进度条标出输入、输出、缓存占比。仅支持 OpenAI 兼容服务，默认 Responses 可切 Chat Completions，密钥本地加密保存。"),
                        ChangelogItem("聊天总结", "长按聊天“＋”打开，可选最近 1 小时至 7 天或自定义区间（最长 30 天）；全部可读内容分段整理并分层合并，已完成片段可复用；展示五种摘要重点，结果含统计并支持文字与图片，消息类型统计补充通话。"),
                        ChangelogItem("好友与群自动回复", "按通讯录选择好友与群，收到新消息或真实 @我 后按顺序回复；可设置读取条数与自定义提示词，默认提示词按聊天助手口吻回答并保留不确定时反问；按账号或会话清空上下文，退出登录即取消。"),
                        ChangelogItem("自动抢红包与收款", "后台领取普通及企业红包，确认发给当前账号的待领取转账，默认关闭；红包与转账延迟可分别设置，名单可搜索；统计成功次数、累计金额与失败次数，切号或改配置时复核。"),
                        ChangelogItem("消息总结与编辑", "气泡长按提供带图标的“精简总结”，可查看和复制单条要点；文本与模板设置改用草稿编辑器，取消不改值；确认窗统一先关窗再执行，保存与删除成功后弹窗不残留。"),
                        ChangelogItem("标签与选择窗", "功能分类、选择好友与总结结果共用同一分段标签，不铺底色，选中胶囊在页面与弹窗内一致，超宽时横向滚动；支付名单与 AI 回复对象共用可搜索选择窗，切换标签或搜索保留已选。"),
                        ChangelogItem("显示名与图标", "防撤回、总结标题与选人列表统一使用微信原生显示名，同名成员按账号区分；启动诊断保留首页入口与设备标识，关闭状态的功能图标仍然可见，补齐 AI 相关图标。")
                )
        ),
        ChangelogEntry(
                version = "1.5.2",
                title = "功能分类",
                summary = "按类别查找功能，保留熟悉的卡片。",
                changes = listOf(
                        ChangelogItem("分类进入", "功能页按聊天消息、语音与图片、朋友圈、广告和实用工具分类，点击分类查看功能卡片；模块入口与诊断收在设置中，搜索仍可直接查找全部功能。"),
                        ChangelogItem("移除分组折叠", "移除上一版的展开、收起动画和折叠记忆；保留 Miuix 卡片、行尾开关、单行摘要与原有详情操作。")
                )
        ),
        ChangelogEntry(
                version = "1.5.1",
                title = "界面升级",
                summary = "升级组件，整理功能与图标。",
                changes = listOf(
                        ChangelogItem(
                                "升级界面组件",
                                "Miuix 更新至 0.9.5-rc04，纳入背景模糊、玻璃渲染、弹窗安全区域和主题交互反馈的改进。"
                        ),
                        ChangelogItem(
                                "更新图标",
                                "统一核对导航、功能和设置图标；主页恢复房屋图标，修正展开、重启、模糊与工具图标，Xposed API 使用 XMillet 的同款矢量标识。"
                        ),
                        ChangelogItem(
                                "调整更新日志",
                                "去掉日期，版本摘要使用单行，展开后按段落阅读完整变化；后续每次更新同步维护说明。"
                        ),
                        ChangelogItem(
                                "整理功能列表",
                                "保留卡片外的原分组标题，点击标题展开或收起；按可视范围统一弹簧收展，长列表超出屏幕时也能看到开合过程，展开后可滚动查看全部功能；箭头与按压反馈沿用 Miuix 节奏，圆角随内容平滑收拢。首次默认全部展开并记住各组选择，重新打开设置仍保留；搜索直接展示匹配功能，副标题统一单行。"
                        )
                )
        ),
        ChangelogEntry(
                version = "1.5.0",
                title = "适配与体验完善",
                summary = "完善适配、诊断与消息恢复。",
                changes = listOf(
                        ChangelogItem(
                                "完善适配与诊断",
                                "支持自动适配、缓存复用和手动重新适配，展示解析进度、功能不可用原因、命中统计及进程启动与退出记录。"
                        ),
                        ChangelogItem(
                                "优化 QQ 消息与入口",
                                "完善文字、图片和视频在冷启动、首次进入及连续刷新时的撤回恢复，修正设置入口偶发出现在聊天页的问题。"
                        ),
                        ChangelogItem(
                                "整理数据管理",
                                "加入配置导入导出、适配缓存与本地记录清理，完善编辑消息原文恢复、失败备份保留和配置读取反馈。"
                        ),
                        ChangelogItem(
                                "完善设置界面",
                                "整理主页、功能和设置导航，支持功能搜索、主题、悬浮底栏、模糊与侧滑返回；在「项目与许可」下方加入更新日志。"
                        )
                )
        ),
        ChangelogEntry(
                version = "1.4.0",
                title = "实用工具",
                summary = "新增资料、登录和定位工具。",
                changes = listOf(
                        ChangelogItem(
                                "新增资料查询",
                                "在好友和群资料页显示并复制原始 ID，支持脱敏实名校验及群成员发言历史入口。"
                        ),
                        ChangelogItem(
                                "新增登录与定位辅助",
                                "加入平板模式、自动登录确认和虚拟定位，支持地图选点、经纬度输入及小程序定位独立控制。"
                        ),
                        ChangelogItem(
                                "新增显示与发送工具",
                                "支持指定骰子猜拳结果、修改本机零钱金额显示，以及查看红包金额、人数和领取时间。"
                        ),
                        ChangelogItem(
                                "新增扫码与更新控制",
                                "支持相册扫码来源伪装和屏蔽微信热更新补丁。"
                        )
                )
        ),
        ChangelogEntry(
                version = "1.3.0",
                title = "广告处理",
                summary = "扩展小程序、公众号与 QQ 去广告。",
                changes = listOf(
                        ChangelogItem(
                                "新增小程序广告处理",
                                "支持隐藏开屏和插屏广告、跳过激励视频，以及清理页面中的标准嵌入广告位。"
                        ),
                        ChangelogItem(
                                "新增公众号广告处理",
                                "分别清理文章正文、订阅号和推荐列表中的标准广告位，保留作者正文内容。"
                        ),
                        ChangelogItem(
                                "新增 QQ 闪屏广告隐藏",
                                "隐藏 QQ 启动闪屏广告，各类广告使用独立开关。"
                        )
                )
        ),
        ChangelogEntry(
                version = "1.2.0",
                title = "朋友圈增强",
                summary = "保留动态，增强详情与互动。",
                changes = listOf(
                        ChangelogItem(
                                "新增朋友圈防删除",
                                "在本机保留开启后新删除的动态，配合删除状态标记，在内容重新公开后撤销旧标记。"
                        ),
                        ChangelogItem(
                                "新增底部详情与去广告",
                                "以完整时间和自定义模板展示动态信息，支持隐藏可见范围图标及朋友圈信息流广告。"
                        ),
                        ChangelogItem(
                                "新增伪集赞与伪评论",
                                "为本机动态添加虚构点赞和评论，支持人数、昵称与内容设置及单条清理。"
                        )
                )
        ),
        ChangelogEntry(
                version = "1.1.0",
                title = "语音与图片",
                summary = "扩展语音、原图与消息编辑。",
                changes = listOf(
                        ChangelogItem(
                                "新增语音转发保存",
                                "支持聊天和收藏语音的转发及 MP3 保存，转发与保存分别控制，并提供语音显示时长设置。"
                        ),
                        ChangelogItem(
                                "新增图片与表情辅助",
                                "支持保存聊天表情，发送图片时自动勾选原图，查看大图时自动请求原图。"
                        ),
                        ChangelogItem(
                                "新增消息编辑",
                                "长按修改聊天正文和引用内容，保存原文备份并支持恢复。"
                        ),
                        ChangelogItem(
                                "放宽发送限制",
                                "支持通话期间发送语音、播放视频，并放宽单次转发的会话数量限制。"
                        )
                )
        ),
        ChangelogEntry(
                version = "1.0.0",
                title = "基础聊天",
                summary = "加入基础聊天增强与设置。",
                changes = listOf(
                        ChangelogItem(
                                "加入基础消息增强",
                                "微信与 QQ 支持防撤回、消息时间和长按复读，撤回提示与时间样式可自定义。"
                        ),
                        ChangelogItem(
                                "加入聊天隐私设置",
                                "微信支持隐藏向对方发送的「正在输入」状态。"
                        ),
                        ChangelogItem(
                                "加入模块设置入口",
                                "提供宿主内设置页、功能独立开关、启动诊断及微信加号菜单入口。"
                        )
                )
        )
)
