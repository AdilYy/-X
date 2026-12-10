package com.x.ai

import com.x.api.ApiMedia
import com.x.feature.wechat.ApiAudioCodec
import java.io.File

/** 按账号、原会话和具体提问隔离的一次媒体回复。 */
internal class AiReplyMedia {
    data class Key(val owner: String, val talker: String, val message: Long)
    data class Attachment(val media: ApiMedia, val voice: ApiAudioCodec.Result? = null)
    data class Bundle(val directory: File, val attachments: List<Attachment>, val apiSnapshot: String?)
    private val pending = HashMap<Key, Bundle>()

    @Synchronized fun publish(key: Key, bundle: Bundle): AiCancellation {
        pending.put(key, bundle)?.directory?.deleteRecursively()
        return AiCancellation { synchronized(this) {
            if (pending[key] === bundle) { pending.remove(key); bundle.directory.deleteRecursively() }
        } }
    }
    @Synchronized fun take(key: Key): Bundle? = pending.remove(key)
    @Synchronized fun clear() { pending.values.forEach { it.directory.deleteRecursively() }; pending.clear() }
}
