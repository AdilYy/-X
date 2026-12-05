package com.x.dex

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * 从模块 APK 里解出 native 库再加载。
 *
 * 宿主进程的 linker 只认自己的 lib 目录，模块 APK 里的 so 必须先落到可写目录再 dlopen。
 * 同一代 ClassLoader 共用一个目录，解出的文件名带 CRC，模块内容变了自然换新文件。
 */
internal object NativeLibLoader {

    private const val ABI = "arm64-v8a"

    private val lock = Any()

    /** 解出模块 APK 里的 `lib/<abi>/lib<name>.so`，返回可直接加载的文件；已解过直接复用。 */
    fun extract(host: Context, moduleApk: String?, name: String, dirName: String): File {
        requireArm64(name)
        val apk = moduleApk?.takeIf { File(it).isFile }
                ?: throw IllegalStateException("模块 APK 路径不可用，无法解出 lib$name.so")
        val apkFile = File(apk)
        // 一代目录对应一次模块安装：同一版本的多个进程共用一份解压结果，重装后换新目录。
        val generation = "g" + java.lang.Long.toHexString(apkFile.length()) + "-" +
                java.lang.Long.toHexString(apkFile.lastModified())
        return synchronized(lock) {
            ZipFile(apk).use { zip ->
                val target = extractEntry(host, zip, name, dirName, generation)
                prune(File(host.cacheDir, dirName), generation)
                target
            }
        }
    }

    /** 换掉已损坏的 so：删掉旧文件再按同一个 CRC 文件名重新解一遍。 */
    fun reextract(host: Context, moduleApk: String?, name: String, dirName: String): File {
        extract(host, moduleApk, name, dirName).delete()
        return extract(host, moduleApk, name, dirName)
    }

    /** 解压到缓存目录，锁文件串行化同名文件的并发写入。 */
    private fun extractEntry(
            host: Context,
            apk: ZipFile,
            name: String,
            dirName: String,
            generation: String
    ): File {
        val entry = apk.getEntry("lib/$ABI/lib$name.so")
                ?: throw IllegalStateException("模块 APK 缺少 lib/$ABI/lib$name.so")
        val dir = File(File(host.cacheDir, dirName), "$generation/$ABI")
        if (!dir.isDirectory && !dir.mkdirs()) {
            throw IllegalStateException("无法创建 native 缓存目录: $dir")
        }
        val target = File(dir, "lib$name-" + java.lang.Long.toHexString(entry.crc) + ".so")
        RandomAccessFile(File(dir, target.name + ".lock"), "rw").use { lockFile ->
            lockFile.channel.lock().use {
                if (!target.isFile || (entry.size >= 0 && target.length() != entry.size)) {
                    write(apk, entry, target)
                }
            }
        }
        return target
    }

    /** 删掉旧版本留下的解压目录：模块重装后旧目录里是已经用不到的 so。 */
    private fun prune(root: File, generation: String) {
        val dirs = root.listFiles() ?: return
        for (dir in dirs) {
            if (!dir.isDirectory || dir.name == generation) continue
            try {
                dir.deleteRecursively()
            } catch (_: Throwable) {
            }
        }
    }

    /** 解压并校验 CRC。 */
    private fun write(apk: ZipFile, entry: ZipEntry, target: File) {
        val temp = File(target.path + ".tmp-" + Process.myPid())
        try {
            val crc = CRC32()
            apk.getInputStream(entry).use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val size = input.read(buffer)
                        if (size <= 0) break
                        output.write(buffer, 0, size)
                        crc.update(buffer, 0, size)
                    }
                    output.fd.sync()
                }
            }
            if (entry.crc >= 0 && crc.value != entry.crc) {
                throw IllegalStateException("${entry.name} CRC 校验失败")
            }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    /** 检查 64 位环境。 */
    private fun requireArm64(name: String) {
        if (!Process.is64Bit()) throw IllegalStateException("仅支持 64 位宿主进程")
        if (ABI !in Build.SUPPORTED_ABIS) {
            throw IllegalStateException("设备不支持 $ABI，无法加载 lib$name.so")
        }
    }

}
