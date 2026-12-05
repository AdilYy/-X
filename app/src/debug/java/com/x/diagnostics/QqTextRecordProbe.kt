package com.x.diagnostics

import com.x.compat.qq.QqAccess
import com.x.core.Reflect
import dalvik.system.PathClassLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 独立 Android 进程中的真实 QQ 文字记录验证。 */
object QqTextRecordProbe {
    @JvmStatic fun main(args: Array<String>) {
        require(args.size in 1..2)
        val loader = PathClassLoader(args[0], QqTextRecordProbe::class.java.classLoader)
        val recordClass = loader.loadClass("com.tencent.qqnt.kernel.nativeinterface.MsgRecord")
        val texts = arrayListOf("普通文字\n第二行", "[视频]")
        var archived = 0
        if (args.size == 2) {
            val entries = JSONArray(File(args[1]).readText())
            for (index in 0 until entries.length()) {
                val saved = entries.getJSONObject(index)
                if (!QqAccess.isTextType(saved.optInt("y"), saved.optInt("z")) ||
                        saved.optString("e").isNotEmpty() || saved.optString("x").isEmpty()) continue
                texts.add(saved.getString("x"))
                archived++
            }
        }
        for (text in texts) {
            val element = QqAccess.newTextElement(loader, text) ?: error("Cannot create text element")
            check(QqAccess.isPlainText(listOf(element)))
            val shot = QqAccess.snapshotElements(listOf(element)) ?: error("No text snapshot")
            val elements = QqAccess.rebuildElements(loader, JSONObject(shot.toString()))
                    ?: error("Cannot rebuild text snapshot")
            val record = recordClass.getDeclaredConstructor().newInstance()
            check(QqAccess.setElements(loader, record, elements))
            check(QqAccess.setMsgType(loader, record, QqAccess.TEXT_MSG_TYPE, QqAccess.TEXT_MSG_SUB_TYPE))
            check(QqAccess.msgType(loader, record) == 2 && QqAccess.subMsgType(loader, record) == 1)
            check(QqAccess.textOfElements(QqAccess.elements(loader, record)!!) == text)
            val type = Reflect.read(elements.single(), Reflect.field(elements.single()?.javaClass, "elementType"))
            check((type as? Number)?.toInt() == 1)
        }
        println("QQ_TEXT_RECORD_PROBE_PASS type=2/1 multiline=true placeholderText=true archivedText=$archived cases=${texts.size}")
    }
}
