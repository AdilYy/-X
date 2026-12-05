package com.x.adapt.wechat

import com.x.adapt.TargetReport

/**
 * 微信宿主里只能按名字定位的混淆符号。
 *
 * 这些类没有可用于锚点规则的字符串种子或调用条件，逐版本核对后集中在此，
 * 换版本时只需要改这一处。
 */
object WeChatSymbols {

    /** 一个只能按名字定位的宿主类。 */
    class Symbol(val id: String, val label: String, val className: String)

    /** 消息存储服务入口。 */
    const val MESSAGE_SERVICE = "com.tencent.mm.plugin.messenger.foundation.h2"

    /** 服务定位表，按接口类取实例。 */
    const val SERVICE_LOCATOR = "zp0.j1"

    /** 消息实体。 */
    const val MESSAGE_ENTITY = "com.tencent.mm.storage.f9"

    /** 表情包解码器。 */
    const val EMOJI_DECODER = "jr.a"

    /** 引用消息发送入口。 */
    const val QUOTE_SENDER = "com.tencent.mm.pluginsdk.model.app.k0"

    /** 语音信息工具，按文件名读时长。 */
    const val VOICE_INFO = "q71.e1"

    /** 语音发送场景。 */
    const val VOICE_SCENE = "q71.o"

    /** 语音文件名生成与存储操作。 */
    const val VOICE_FILE = "q71.n1"

    /** 语音路径识别。 */
    const val VOICE_PATH = "q71.c1"

    /** 语音消息对象。 */
    const val VOICE_MESSAGE = "q71.d1"

    /** 语音存储入口。 */
    const val VOICE_STORAGE = "q71.w0"

    /** 发送队列。 */
    const val SEND_QUEUE = "w41.i9"

    /** 当前登录账号。 */
    const val CURRENT_USER = "w41.z1"

    /** 队列场景基类。 */
    const val SCENE_BASE = "com.tencent.mm.modelbase.n1"

    /** 队列实现。 */
    const val QUEUE_IMPL = "com.tencent.mm.modelbase.s1"

    /** 文件系统服务。 */
    const val VFS_SERVICE = "ep3.u0"

    /** 文件系统实例提供者。 */
    const val VFS_PROVIDER = "fi5.n0"

    /** 文件系统上下文。 */
    const val VFS_CONTEXT = "jv5.x"

    /** 文件系统路径操作。 */
    const val VFS_PATH = "mc0.b"

    /** 文件系统底层文件操作。 */
    const val VFS_FILE = "com.tencent.mm.vfs.z6"

    /** 腾讯定位组件里的结果实现，由组件自身的加载器加载，不在宿主 APK 内。 */
    const val LOCATION_IMPL = "c.t.m.sapp.g.ez"

    /** 全部符号，供适配自检。 */
    val ALL: List<Symbol> = listOf(
            Symbol("wechat_symbol_message_service", "消息服务", MESSAGE_SERVICE),
            Symbol("wechat_symbol_service_locator", "服务定位表", SERVICE_LOCATOR),
            Symbol("wechat_symbol_message_entity", "消息实体", MESSAGE_ENTITY),
            Symbol("wechat_symbol_emoji_decoder", "表情解码器", EMOJI_DECODER),
            Symbol("wechat_symbol_quote_sender", "引用发送入口", QUOTE_SENDER),
            Symbol("wechat_symbol_voice_info", "语音信息工具", VOICE_INFO),
            Symbol("wechat_symbol_voice_scene", "语音发送场景", VOICE_SCENE),
            Symbol("wechat_symbol_voice_file", "语音文件名工具", VOICE_FILE),
            Symbol("wechat_symbol_voice_path", "语音路径识别", VOICE_PATH),
            Symbol("wechat_symbol_voice_message", "语音消息对象", VOICE_MESSAGE),
            Symbol("wechat_symbol_voice_storage", "语音存储入口", VOICE_STORAGE),
            Symbol("wechat_symbol_send_queue", "发送队列", SEND_QUEUE),
            Symbol("wechat_symbol_current_user", "当前账号", CURRENT_USER),
            Symbol("wechat_symbol_scene_base", "队列场景基类", SCENE_BASE),
            Symbol("wechat_symbol_queue_impl", "队列实现", QUEUE_IMPL),
            Symbol("wechat_symbol_vfs_service", "文件系统服务", VFS_SERVICE),
            Symbol("wechat_symbol_vfs_provider", "文件系统实例", VFS_PROVIDER),
            Symbol("wechat_symbol_vfs_context", "文件系统上下文", VFS_CONTEXT),
            Symbol("wechat_symbol_vfs_path", "文件系统路径", VFS_PATH),
            Symbol("wechat_symbol_vfs_file", "文件系统底层文件", VFS_FILE)
    )

    /**
     * 把加载不到的符号登记为可选缺失。
     *
     * 可选缺失不影响宿主整体可用性判定，只出现在接口明细里；
     * 命中项不登记，避免报告被固定条目占满。
     */
    fun reportMissing(loader: ClassLoader, report: TargetReport) {
        for (symbol in ALL) {
            val present = runCatching {
                Class.forName(symbol.className, false, loader)
            }.isSuccess
            if (!present) report.optionalMissing(symbol.id, symbol.className, symbol.label)
        }
    }
}
