package com.x.feature.wechat

import android.os.Handler
import android.os.Looper
import com.x.adapt.wechat.WeChatSymbols
import com.x.core.Reflect
import com.x.feature.FeatureContext
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.FutureTask

/** 语音发送的宿主成员与主线程调度。 */
internal class VoiceHostSend(private val context: FeatureContext) {
    private val loader = context.loader
    private val remove = context.target("voice_info_remove")
    private val fail = context.target("voice_send_fail")

    fun account(): String = method(type(WeChatSymbols.CURRENT_USER), "u", String::class.java, true)
            .invoke(null) as? String ?: ""

    fun duration(fileName: String): Int {
        val messageClass = type(WeChatSymbols.VOICE_MESSAGE)
        val info = method(type(WeChatSymbols.VOICE_INFO), "k", messageClass, true, String::class.java)
                .invoke(null, fileName) ?: return 0
        return Reflect.field(messageClass, "l")?.getInt(info) ?: 0
    }

    fun prepare(
            account: String, talker: String, source: String, prefix: String, length: Int,
            fromFile: Boolean, enabled: () -> Boolean
    ): VoiceSendWork {
        check(account.isNotEmpty() && account == account()) { "语音账号已变化" }
        check(enabled()) { "语音发送已关闭" }
        val fileClass = type(WeChatSymbols.VOICE_FILE)
        val messageClass = type(WeChatSymbols.VOICE_MESSAGE)
        val infoClass = type(WeChatSymbols.VOICE_INFO)
        val entityClass = type(WeChatSymbols.MESSAGE_ENTITY)
        val removeMethod = remove
        val failMethod = fail
        removeMethod?.let {
            check(it.declaringClass == fileClass && !Modifier.isStatic(it.modifiers) &&
                    it.parameterTypes.contentEquals(arrayOf(String::class.java)) &&
                    it.returnType == Boolean::class.javaPrimitiveType)
            it.isAccessible = true
        }
        failMethod?.let {
            check(Modifier.isStatic(it.modifiers) && it.declaringClass == infoClass &&
                    it.parameterTypes.contentEquals(arrayOf(String::class.java)) &&
                    it.returnType == Boolean::class.javaPrimitiveType)
            it.isAccessible = true
        }
        val insert = method(fileClass, WeChatSymbols.VOICE_FILE_INSERT,
                Boolean::class.javaPrimitiveType!!, false, messageClass)
        val record = method(infoClass, "u", Boolean::class.javaPrimitiveType!!, true,
                String::class.java, Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!,
                entityClass, String::class.java)
        val sceneBase = type(WeChatSymbols.SCENE_BASE)
        val queueClass = type(WeChatSymbols.QUEUE_IMPL)
        val queueGetter = method(type(WeChatSymbols.SEND_QUEUE), "e", queueClass, true)
        val submit = method(queueClass, "g", Boolean::class.javaPrimitiveType!!, false, sceneBase)
        val sceneCtor = type(WeChatSymbols.VOICE_SCENE)
                .getDeclaredConstructor(String::class.java, Int::class.javaPrimitiveType).apply { isAccessible = true }
        val newFile = method(fileClass, WeChatSymbols.VOICE_FILE_NEW, String::class.java, true,
                String::class.java, String::class.java)
                .invoke(null, account, prefix) as? String
        check(!newFile.isNullOrEmpty()) { "语音文件名不可用" }
        val storage = method(type(WeChatSymbols.VOICE_STORAGE), WeChatSymbols.VOICE_STORAGE_GET,
                fileClass, true).invoke(null)
        check(storage != null) { "语音存储未就绪" }
        val message = messageClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        val now = System.currentTimeMillis() / 1000L
        for ((field, value) in listOf("b" to newFile, "c" to talker, "d" to newFile,
                "j" to now, "k" to now, "i" to 1, "n" to account, "a" to -1)) {
            check(Reflect.write(message, Reflect.field(messageClass, field), value)) { "语音字段写入失败" }
        }
        val paths = VoicePathSupport.hostPaths(loader)
        val src = if (fromFile) source else paths.source(source)
        val dst = paths.target(newFile)
        check(!src.isNullOrEmpty() && !dst.isNullOrEmpty()) { "语音路径不可用" }
        val copy = method(type(WeChatSymbols.VFS_FILE), "d", Long::class.javaPrimitiveType!!, true,
                String::class.java, String::class.java, Boolean::class.javaPrimitiveType!!)
        val sourceFile = File(src)
        val targetFile = File(dst)
        var insertAttempted = false
        var ownsCopy = false
        return object : VoiceSendWork {
            override fun sameAccount(): Boolean = onHost { account == account() }
            override fun allowed(): Boolean = onHost { account == account() && enabled() }
            override fun insert(): Boolean = onHost {
                check(account == account() && enabled())
                insertAttempted = true
                insert.invoke(storage, message) == true
            }
            override fun copy() {
                VoiceSendFiles.copy(sourceFile, targetFile,
                        { (copy.invoke(null, src, dst, false) as? Long) ?: -1L }, fromFile,
                        { ownsCopy = true })
            }
            override fun record(): Boolean = onHost {
                check(account == account() && enabled())
                record.invoke(null, newFile, length, 0, null, null) == true
            }
            override fun submit(): Boolean = onHost {
                check(account == account() && enabled())
                val queue = requireNotNull(queueGetter.invoke(null)) { "语音队列未就绪" }
                val scene = sceneCtor.newInstance(newFile, 0)
                submit.invoke(queue, scene) == true
            }
            override fun remove(): Boolean = onHost {
                account == account() && insertAttempted && removeMethod?.invoke(storage, newFile) == true
            }
            override fun deleteCopy(): Boolean = !ownsCopy || !targetFile.exists() || targetFile.delete()
            override fun markFailed(): Boolean = onHost {
                account == account() && failMethod?.invoke(null, newFile) == true
            }
        }
    }

    private fun type(symbol: String): Class<*> = requireNotNull(Reflect.classOf(symbol, loader))

    private fun method(owner: Class<*>, name: String, result: Class<*>?, static: Boolean,
                       vararg params: Class<*>): Method {
        val method = requireNotNull(Reflect.methodUp(owner, name, *params)) { "语音宿主方法不可用" }
        check(Modifier.isStatic(method.modifiers) == static && (result == null || method.returnType == result))
        return method
    }

    companion object {
        fun <T> onHost(action: () -> T): T {
            if (Looper.myLooper() == Looper.getMainLooper()) return action()
            val task = FutureTask(action)
            check(Handler(Looper.getMainLooper()).post(task)) { "宿主主线程不可用" }
            return task.get()
        }
    }
}
