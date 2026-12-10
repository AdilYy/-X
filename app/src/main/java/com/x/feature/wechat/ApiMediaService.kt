package com.x.feature.wechat

import android.os.Handler
import android.os.Looper
import com.x.ai.AiCancellation
import com.x.ai.AiWorkQueue
import com.x.api.*
import com.x.feature.FeatureContext
import com.x.host.SelfAccount
import java.io.File
import java.util.UUID

internal object ApiMediaRuntime {
    @Volatile var current: ApiMediaService? = null
        private set
    @Synchronized fun bind(context: FeatureContext): ApiMediaService = current ?: ApiMediaService(context).also { current = it }
    @Synchronized fun reset(service: ApiMediaService) { if (current === service) { service.close(); current = null } }
}

/** 一次接口请求得到的原始结果、目录与配置快照。 */
internal data class ApiMediaResult(val media: ApiMedia, val directory: File, val config: String)

/** 通用接口结果的获取、音频转换与宿主提交。 */
internal class ApiMediaService(private val context: FeatureContext) {
    private val app = requireNotNull(context.appContext).applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val work = AiWorkQueue({ check(main.post(it)) })
    private val store = ApiStore(app)
    private val host = VoiceHostSend(context)

    private val stopAccount = SelfAccount.observe(app) { cancel() }
    fun account(): String = SelfAccount.wxid(app)
    fun enabled(): Boolean = context.hooks.isActive && FeatureSwitch.on(context.config, WeChatFeatures.API_MESSAGE.configKey, false)
    private fun verify(owner: String) {
        check(owner.isNotBlank() && owner == account()) { "登录账号已变化，请重新打开" }
        check(enabled()) { "该功能已关闭" }
    }
    fun profiles(callback: (Result<Pair<List<ApiProfile>, String>>) -> Unit): AiCancellation = work.submit(block = {
        store.profiles() to store.defaultId()
    }, callback = callback)

    fun download(owner: String, profile: ApiProfile, inputs: Map<String, String>,
                 progress: (ApiStage) -> Unit, callback: (Result<ApiMediaResult>) -> Unit): AiCancellation {
        val call = ApiCall()
        return work.submit(call, block = {
            verify(owner)
            val snapshot = store.snapshot()
            check(store.profiles().any { it.id == profile.id && it.enabled }) { "接口已停用，请重新选择" }
            val directory = File(app.cacheDir, "$CACHE_DIRECTORY/${UUID.randomUUID()}")
            try {
                val media = call.result(profile, inputs, directory) { stage ->
                    call.check(); verify(owner)
                    main.post { if (enabled() && account() == owner) progress(stage) }
                }
                call.check(); verify(owner)
                check(snapshot == store.snapshot()) { "接口配置已变化，请重新生成" }
                ApiMediaResult(media, directory, snapshot)
            } catch (failure: Throwable) { directory.deleteRecursively(); throw failure }
        }, callback = callback)
    }

    fun convert(owner: String, source: ApiMediaResult, progress: (ApiStage) -> Unit, callback: (Result<ApiAudioCodec.Result>) -> Unit): AiCancellation {
        val call = ApiCall()
        return work.submit(call, block = {
            verify(owner)
            check(source.config == store.snapshot()) { "接口配置已变化，请重新生成" }
            require(source.media.kind == ApiKind.AUDIO) { "接口返回的内容不是音频" }
            val result = ApiAudioCodec.convert(source.media.file, source.directory, context.loader, {
                call.check(); verify(owner)
            }, { text, fraction -> main.post { if (enabled() && account() == owner) progress(ApiStage(text, fraction)) } })
            call.check(); verify(owner)
            check(source.config == store.snapshot()) { "接口配置已变化，请重新生成" }
            result
        }, callback = callback)
    }

    fun send(owner: String, talker: String, source: ApiMediaResult, result: ApiAudioCodec.Result,
             callback: (Result<VoiceSendOperation.Result>) -> Unit): AiCancellation {
        val call = ApiCall()
        return work.submit(call, block = {
            verify(owner); call.check()
            check(source.config == store.snapshot()) { "接口配置已变化，请重新生成" }
            require(talker.isNotBlank() && result.duration in 1..60_000 && result.silk.isFile) { "语音或原会话已不可用" }
            SilkAudio.frames(result.silk.readBytes())
            val operation = VoiceHostSend.onHost {
                call.check(); verify(owner)
                check(host.account() == owner) { "宿主账号已变化" }
                host.prepare(owner, talker, result.silk.absolutePath, "silk_", result.duration, true) {
                    runCatching { call.check(); verify(owner); source.config == store.snapshot() }.getOrDefault(false)
                }
            }
            VoiceSendOperation.run(operation)
        }, callback = callback)
    }

    fun release(source: ApiMediaResult?) {
        if (source == null) return
        val root = File(app.cacheDir, CACHE_DIRECTORY).canonicalFile
        try {
            work.submit(block = {
                val directory = source.directory.canonicalFile
                if (directory.parentFile == root && directory.name.matches(Regex("[a-f0-9-]{36}"))) directory.deleteRecursively()
            }, callback = {})
        } catch (_: IllegalStateException) {
        }
    }
    fun cancel() = work.cancelAll()
    fun close() { stopAccount(); work.close() }

    companion object {
        const val CACHE_DIRECTORY = "x-api-media"
        const val CACHE_MAX_BYTES = 64L * 1024 * 1024
        const val CACHE_MAX_AGE_MS = 24L * 60 * 60 * 1000
    }
}
