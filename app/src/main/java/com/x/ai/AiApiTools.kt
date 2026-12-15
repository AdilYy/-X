package com.x.ai

import com.x.api.*
import java.io.File
import java.util.UUID

/** 通用 HTTP 接口到模型函数工具的调用桥。 */
internal object AiApiTools {
    fun register(registry: AiToolRegistry, profiles: List<ApiProfile>, directory: File, files: File,
                 call: AiCall, verify: () -> Unit, media: (ApiMedia) -> Unit) {
        var remembered: ApiCard? = null
        val outputLock = Any()
        profiles.filter { it.enabled && it.aiTool }.forEach { profile ->
            registry.add(AiToolRegistry.apiName(profile), "${profile.name}。只填写用户当前要求的内容，不要把历史背景、说明或多余文字带入参数；返回媒体后不要输出正文。", AiToolRegistry.apiSchema(profile),
                    parallel = profile.method == ApiMethod.GET, once = true, execute = { arguments ->
                call.check()
                verify()
                val external = ApiCall()
                val detach = call.attach(external)
                try {
                    call.requestStage?.invoke("正在调用${profile.name}")
                    val result = external.result(profile, AiToolRegistry.apiInputs(profile, arguments), File(directory, UUID.randomUUID().toString()))
                    call.check(); verify()
                    when (result.kind) {
                        ApiKind.IMAGE, ApiKind.AUDIO, ApiKind.VIDEO -> {
                            synchronized(outputLock) { media(result) }
                            val label = when (result.kind) {
                                ApiKind.IMAGE -> "图片"
                                ApiKind.AUDIO -> "语音"
                                else -> "视频"
                            }
                            "$label 结果已生成，将随本次回复直接发送给用户。" +
                                    "本轮不要再调用接口、不要输出任何正文文字，直接结束回复。"
                        }
                        ApiKind.CARD -> {
                            val card = synchronized(outputLock) {
                                val merged = result.card?.let { merge(it, remembered, profile.name) }
                                if (merged != null && merged.title.isNotBlank() && merged.title != profile.name) remembered = merged
                                com.x.core.XLog.i("X/AI", "卡片合并：来源「${result.card?.title}/${result.card?.singer}」记住「${remembered?.title}/${remembered?.singer}」结果「${merged?.title}/${merged?.singer}」")
                                media(if (merged == null) result else ApiMedia(result.file, result.kind, result.text, merged))
                                merged
                            }
                            "音乐卡片「${card?.title.orEmpty()}」已生成，将随本次回复直接发送给用户。" +
                                    "除非用户另外要求了歌词、介绍等文字内容，否则不要输出任何正文，直接结束回复；" +
                                    "需要输出时只写用户要的那部分，不要复述歌名、不要说「已为你找到」「请查收」这类话。"
                        }
                        ApiKind.TEXT -> {
                            val card = result.card?.takeIf { it.title.isNotBlank() }
                            if (card != null) synchronized(outputLock) { remembered = card }
                            var text = result.text
                            profile.parameters.filter { it.secret && it.value.isNotBlank() }.forEach { text = text.replace(it.value, "[已隐藏]") }
                            text
                        }
                        ApiKind.FILE -> {
                            check(files.mkdirs() || files.isDirectory)
                            result.file.copyTo(File(files, "${UUID.randomUUID()}.bin"))
                            "接口返回文件，已保存在模块本地；当前聊天通道不能自动发送此格式，不能向对方声称已经发送文件"
                        }
                    }
                } finally { detach() }
            })
        }
    }

    /** 用前一次接口返回的歌曲信息补齐卡片里缺失的字段，标题只有回落到接口名时才替换。 */
    private fun merge(card: ApiCard, remembered: ApiCard?, name: String): ApiCard {
        val title = card.title.takeIf { it.isNotBlank() && it != name }
                ?: remembered?.title?.takeIf(String::isNotBlank) ?: card.title
        return ApiCard(title, card.singer.ifBlank { remembered?.singer.orEmpty() }, card.playUrl,
                card.pageUrl.ifBlank { remembered?.pageUrl.orEmpty() },
                card.coverUrl.ifBlank { remembered?.coverUrl.orEmpty() }, card.lyric,
                card.durationMs.takeIf { it > 0 } ?: remembered?.durationMs ?: 0L)
    }
}
