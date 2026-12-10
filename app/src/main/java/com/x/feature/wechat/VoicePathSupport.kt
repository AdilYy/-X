package com.x.feature.wechat

import android.content.Context
import com.x.adapt.wechat.WeChatSymbols
import com.x.core.Reflect
import com.x.core.XLog
import java.io.File
import java.io.IOException
import java.lang.reflect.Method
import java.lang.reflect.Modifier

private const val TAG = "X/VoicePath"

/** 语音源路径解析与 MP3 落盘。 */
object VoicePathSupport {

    /** 把语音源文件转成 MP3 并通知媒体库，失败返回 null。 */
    fun saveAsMp3(context: Context, loader: ClassLoader?, imagePath: String?): File? = try {
        saveAsMp3OrThrow(context, loader, imagePath)
    } catch (t: Throwable) {
        XLog.w(TAG, "语音保存失败：${XLog.errorType(t)}")
        null
    }

    /** 把语音源文件转成 MP3 并通知媒体库，失败抛异常并带原因。 */
    fun saveAsMp3OrThrow(context: Context, loader: ClassLoader?, imagePath: String?): File {
        val source = resolveSource(loader, imagePath)
                ?: throw IOException("找不到语音源文件：$imagePath")
        val target = MediaSave.target(context, "Voice", "mp3")
                ?: throw IOException("无法创建保存目录")
        val bytes = try {
            source.readBytes()
        } catch (t: Throwable) {
            target.delete()
            throw IOException("读取语音源文件失败", t)
        }
        val done = if (MediaSave.isMp3(bytes)) {
            try {
                target.writeBytes(bytes)
                true
            } catch (t: Throwable) {
                throw IOException("写入语音文件失败", t)
            }
        } else {
            VoiceCodec.silkToMp3(source, target, loader)
        }
        if (!done || !target.isFile || target.length() <= 0L) {
            target.delete()
            throw IOException("语音转码结果为空")
        }
        MediaSave.scan(context, target, "mp3")
        return target
    }

    /** 解析语音源文件。 */
    fun resolveSource(loader: ClassLoader?, imagePath: String?): File? {
        if (imagePath.isNullOrEmpty()) return null
        val direct = File(imagePath)
        if (direct.isFile && direct.length() > 0L) return direct
        val resolved = resolveByHost(loader, imagePath)
        if (!resolved.isNullOrEmpty()) {
            val file = File(resolved)
            if (file.isFile && file.length() > 0L) return file
        }
        for (candidate in candidates(imagePath)) {
            if (candidate.isFile && candidate.length() > 0L) return candidate
        }
        XLog.w(TAG, "语音源文件未找到：路径长度=${imagePath.length} 宿主已解析=${!resolved.isNullOrEmpty()}")
        return null
    }

    /** 调用宿主语音路径接口解析完整路径。 */
    fun resolveByHost(loader: ClassLoader?, imagePath: String): String? = try {
        if (loader == null) null else hostPaths(loader).source(imagePath)
    } catch (_: Throwable) {
        null
    }

    internal fun hostPaths(loader: ClassLoader): HostPaths {
        fun type(name: String) = requireNotNull(Reflect.classOf(name, loader))
        val getter = requireNotNull(Reflect.methodUp(type(WeChatSymbols.VFS_PROVIDER), "c", Class::class.java))
        check(Modifier.isStatic(getter.modifiers))
        val provider = requireNotNull(getter.invoke(null, type(WeChatSymbols.VFS_SERVICE)))
        val context = requireNotNull(Reflect.readStatic(Reflect.field(type(WeChatSymbols.VFS_CONTEXT), "j")))
        return HostPaths(provider, context, type(WeChatSymbols.VFS_PATH), type(WeChatSymbols.VFS_CONTEXT))
    }

    internal fun fileService(loader: ClassLoader): Any {
        val service = requireNotNull(Reflect.classOf(WeChatSymbols.VFS_SERVICE, loader))
        val getter = requireNotNull(Reflect.methodUp(Reflect.classOf(WeChatSymbols.VFS_PROVIDER, loader), "c", Class::class.java))
        check(Modifier.isStatic(getter.modifiers))
        return requireNotNull(getter.invoke(null, service)) { "宿主文件服务尚未就绪" }
    }

    /** 宿主语音源路径和目标路径。 */
    internal class HostPaths(
            private val provider: Any,
            private val context: Any,
            private val owner: Class<*>,
            private val contextType: Class<*>
    ) {
        fun source(name: String): String? = method("hk", false).invoke(provider, context, name, false) as? String

        fun target(name: String): String? = method("ik", true).invoke(provider, context, name, false, true) as? String

        private fun method(name: String, target: Boolean): Method {
            val params = mutableListOf(contextType, String::class.java, Boolean::class.javaPrimitiveType!!)
            if (target) params.add(Boolean::class.javaPrimitiveType!!)
            val method = requireNotNull(Reflect.methodUp(owner, name, *params.toTypedArray()))
            check(!Modifier.isStatic(method.modifiers) && method.returnType == String::class.java)
            check(method.declaringClass.isInstance(provider))
            return method
        }
    }

    /** 枚举宿主语音目录下的候选文件。 */
    fun candidates(imagePath: String): List<File> {
        val name = File(imagePath).name
        val roots = arrayOf(
                "/storage/emulated/0/Android/data/com.tencent.mm/MicroMsg",
                "/storage/emulated/0/Android/media/com.tencent.mm/MicroMsg",
                "/data/user/0/com.tencent.mm/MicroMsg"
        )
        val result = ArrayList<File>()
        for (root in roots) {
            val children = try {
                File(root).listFiles()
            } catch (_: Throwable) {
                null
            } ?: continue
            for (child in children) {
                if (!child.isDirectory) continue
                result.add(File(child, "voice2/$name"))
                result.add(File(child, "voice/$name"))
                result.add(File(child, "voice2/$name.silk"))
            }
        }
        return result
    }
}
