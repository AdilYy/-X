package com.x.diagnostics

import com.x.compat.qq.QqAccess
import com.x.core.Reflect
import dalvik.system.PathClassLoader
import org.json.JSONObject

/** 在独立 Android 进程核验宿主元素的快照往返。 */
object QqSnapshotProbe {
    @JvmStatic fun main(args: Array<String>) {
        val loader = PathClassLoader(args.single(), QqSnapshotProbe::class.java.classLoader)
        fun instance(name: String): Any = loader.loadClass(
                "com.tencent.qqnt.kernel.nativeinterface.$name"
        ).getDeclaredConstructor().newInstance()
        fun put(target: Any, name: String, value: Any?) {
            check(Reflect.write(target, Reflect.field(target.javaClass, name), value)) { "Cannot write $name" }
        }
        fun get(target: Any, name: String): Any? = Reflect.read(target, Reflect.field(target.javaClass, name))

        val video = instance("VideoElement")
        put(video, "filePath", "/snapshot-probe/video.mp4")
        put(video, "fileUuid", "snapshot-probe-uuid")
        put(video, "fileSize", 8_000_000_001L)
        put(video, "thumbPath", hashMapOf(0 to "/snapshot-probe/small.jpg", 720 to "/snapshot-probe/large.jpg"))
        put(video, "importRichMediaContext", byteArrayOf(0, 1, -1, 127))
        val element = instance("MsgElement")
        put(element, "elementType", 5)
        put(element, "videoElement", video)
        val snapshot = QqAccess.snapshotElements(listOf(element)) ?: error("No snapshot")
        check(!QqAccess.snapshotPartial(snapshot)) { "Partial snapshot: ${snapshot.getJSONArray("a").getJSONObject(0).optString("u")}" }
        val restored = QqAccess.rebuildElements(loader, JSONObject(snapshot.toString()))
                ?: error("Cannot rebuild real QQ elements")
        val media = get(restored.single()!!, "videoElement") ?: error("Video element lost")
        check(get(media, "filePath") == "/snapshot-probe/video.mp4")
        check(get(media, "fileUuid") == "snapshot-probe-uuid")
        check(get(media, "fileSize") == 8_000_000_001L)
        val paths = get(media, "thumbPath") as Map<*, *>
        check(paths.keys.all { it is Int } && paths[720] == "/snapshot-probe/large.jpg")
        check((get(media, "importRichMediaContext") as ByteArray).contentEquals(byteArrayOf(0, 1, -1, 127)))

        val pic = instance("PicElement")
        put(pic, "picSubType", 1)
        val emoji = instance("MsgElement")
        put(emoji, "elementType", 2)
        put(emoji, "picElement", pic)
        check(QqAccess.textOfElements(listOf(emoji)) == "[动画表情]")
        val multiple = QqAccess.snapshotElements(listOf(element, emoji)) ?: error("No multi-element snapshot")
        check(QqAccess.rebuildElements(loader, JSONObject(multiple.toString()))?.size == 2)
        println("QQ_SNAPSHOT_PROBE_PASS video=true integerMapKeys=true bytes=true emoji=true multiElement=true chars=${snapshot.toString().length}")
    }
}
