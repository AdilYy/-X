package com.x.feature.wechat

import android.content.ContentValues
import android.database.Cursor
import com.x.data.EditMessageIdentity
import com.x.data.EditBackup
import com.x.feature.FeatureContext
import com.x.hook.HookManager
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

internal class BackedMessageWriteTest {
    class Message {
        @JvmField var field_msgId = 1L
        @JvmField var field_talker = "peer"
        @JvmField var field_msgSvrId = 100L
        @JvmField var field_createTime = 1700000000000L
        @JvmField var field_type = 1
        @JvmField var field_isSend = 0
        @JvmField var field_content = "edited"
        @JvmField var field_status = 3
        fun convertFrom(cursor: Cursor) { field_content = cursor.getString(0) }
    }
    data class Row(val identity: EditMessageIdentity, var content: String)
    class Database {
        var activePath = "/one/message.db"
        val rows = mutableListOf<Row>()
        var writes = 0
        var selection = ""
        var mutateAfterRead = false
        fun getPath() = activePath
        fun update(table: String, values: ContentValues, where: String, args: Array<String>): Int {
            writes++
            selection = where
            val matched = rows.filter { it.identity.table == table &&
                    it.identity.arguments.contentEquals(args.dropLast(1).toTypedArray()) &&
                    it.content == args.last() }
            matched.forEach { it.content = requireNotNull(values.getAsString("content")) }
            return matched.size
        }
        fun query(sql: String, args: Array<String>): Cursor {
            val names = sql.contains("sqlite_master")
            val values = if (names) rows.map { it.identity.table }.distinct() else {
                val table = sql.substringAfter("FROM ").substringBefore(" WHERE")
                rows.filter { it.identity.table == table && it.identity.arguments.contentEquals(args) }
                        .map { it.content }
            }
            var position = -1
            return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Cursor::class.java)) { _, method, _ ->
                when (method.name) {
                    "moveToFirst" -> { position = 0; values.isNotEmpty() }
                    "moveToNext" -> { position++; position < values.size }
                    "getString" -> values[position].also {
                        if (!names && mutateAfterRead) rows.forEach { row -> row.content = "external" }
                    }
                    "isNull" -> false
                    "close" -> null
                    else -> error("Unexpected cursor call: ${method.name}")
                }
            } as Cursor
        }
    }
    class Storage(@JvmField val database: Database) {
        fun identity(talker: String, id: Long): Message = Message()
        var invalidations = 0
        val notifications = mutableListOf<String>()
        fun doNotify() { invalidations++ }
        fun changed(event: Change) { notifications.add(event.message.field_content) }
    }
    class Change(val talker: String, val action: String, val message: Message, val flags: Int)
    private class Fixture {
        val identity = EditMessageIdentity("one", "/one/message.db", "message", 1, "peer", 100,
                1700000000000, 1, 0)
        val db = Database().apply { rows.add(Row(identity, "edited")) }
        var account = "one"
        val store = Storage(db)
        val api: HostWriteApi
        init {
            val framework = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface::class.java)) {
                _, _, _ -> error("No hooks expected")
            } as XposedInterface
            val method = Storage::class.java.getDeclaredMethod("identity", String::class.java, Long::class.javaPrimitiveType)
            val notify = Storage::class.java.getDeclaredMethod("changed", Change::class.java)
            api = HostWriteApi(FeatureContext(HookManager(framework, "test"), FakeConfig(),
                    mapOf("message_identity" to listOf(method), "message_change_notify" to listOf(notify)),
                    javaClass.classLoader!!), { store }, { account })
        }
    }

    @Test fun `条件写入限定完整身份和实际旧正文`() {
        val fixture = Fixture()
        assertTrue(fixture.api.writeBackedContent(fixture.identity, listOf("edited"), "original"))
        assertEquals(fixture.identity.selection + " AND content=?", fixture.db.selection)
        assertEquals(1, fixture.db.writes)
        assertEquals("original", fixture.db.rows.single().content)
        assertEquals(listOf("original"), fixture.store.notifications)
        assertEquals(1, fixture.store.invalidations)
    }

    @Test fun `切换账号或数据库路径后拒绝写入`() {
        val fixture = Fixture()
        fixture.account = "two"
        assertFalse(fixture.api.writeBackedContent(fixture.identity, listOf("edited"), "original"))
        fixture.account = "one"
        fixture.db.activePath = "/two/message.db"
        assertFalse(fixture.api.writeBackedContent(fixture.identity, listOf("edited"), "original"))
        assertEquals(0, fixture.db.writes)
    }

    @Test fun `同编号其他会话记录不被恢复`() {
        val fixture = Fixture()
        fixture.db.rows[0] = Row(fixture.identity.copy(talker = "other"), "edited")
        assertFalse(fixture.api.writeBackedContent(fixture.identity, listOf("edited"), "original"))
        assertEquals(0, fixture.db.writes)
    }

    @Test fun `正文已经在外部改变时拒绝恢复`() {
        val fixture = Fixture()
        fixture.db.rows[0].content = "external"
        assertFalse(fixture.api.writeBackedContent(fixture.identity, listOf("edited", "original"), "original"))
        assertEquals(0, fixture.db.writes)
    }

    @Test fun `读取后发生并发正文变化由条件更新拒绝`() {
        val fixture = Fixture()
        fixture.db.mutateAfterRead = true
        assertFalse(fixture.api.writeBackedContent(fixture.identity, listOf("edited"), "original"))
        assertEquals(1, fixture.db.writes)
    }

    @Test fun `相同身份存在于多个分表时不猜测`() {
        val fixture = Fixture()
        fixture.db.rows.add(Row(fixture.identity.copy(table = "message_2"), "edited"))
        assertNull(fixture.api.editIdentity(Message()))
        assertEquals(0, fixture.db.writes)
    }

    @Test fun `相同编号记录不唯一时拒绝写入`() {
        val fixture = Fixture()
        fixture.db.rows.add(Row(fixture.identity, "edited"))
        assertFalse(fixture.api.writeBackedContent(fixture.identity, listOf("edited"), "original"))
        assertEquals(0, fixture.db.writes)
    }

    @Test fun `唯一完整消息可以保存所属身份`() {
        val fixture = Fixture()
        assertEquals(fixture.identity, fixture.api.editIdentity(Message()))
    }

    @Test fun `连续编辑重读身份和宿主通知均使用本次内容`() {
        val fixture = Fixture()
        val message = Message()
        assertTrue(fixture.api.writeBackedContent(fixture.identity, listOf("edited"), "first", message))
        assertEquals(fixture.identity, fixture.api.editIdentity(message))
        assertTrue(fixture.api.writeBackedContent(fixture.identity, listOf("first"), "second", message))
        assertEquals("second", fixture.db.rows.single().content)
        assertEquals(fixture.identity, fixture.api.editIdentity(message))
        assertEquals(listOf("first", "second"), fixture.store.notifications)
    }

    @Test fun `旧绑定由本次写入或完整备份覆盖时刷新`() {
        val fixture = Fixture()
        val old = Message()
        assertTrue(fixture.api.writeBackedContent(fixture.identity, listOf("edited"), "new", Message()))
        assertEquals(fixture.identity, fixture.api.editIdentity(old))
        assertEquals("new", old.field_content)
        old.field_content = "edited"
        val backup = EditBackup("1", "edited", null, fixture.identity, "new", "edited")
        assertEquals(fixture.identity, fixture.api.editIdentity(old) { id, cached, stored ->
            EditMessageRecovery.canRefresh(backup, id, cached, stored)
        })
        assertEquals("new", old.field_content)
        fixture.db.rows.single().content = "external"
        assertNull(fixture.api.editIdentity(old) { id, cached, stored ->
            EditMessageRecovery.canRefresh(backup, id, cached, stored)
        })
        assertEquals("new", old.field_content)
    }

    @Test fun `正文冲突不发送宿主成功通知`() {
        val fixture = Fixture()
        fixture.db.mutateAfterRead = true
        assertFalse(fixture.api.writeBackedContent(fixture.identity, listOf("edited"), "new", Message()))
        assertTrue(fixture.store.notifications.isEmpty())
    }
}
