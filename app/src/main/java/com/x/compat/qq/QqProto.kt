package com.x.compat.qq

import com.x.core.XLog
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * QQ NT 推送包的 protobuf 读取与改写。
 *
 * 提供按字段号切包、取子串与重编码三类能力，未识别的字节原样搬运；
 * 解析失败时返回 null，调用方据此保持整包不变。
 */
object QqProto {

    private const val TAG = "X/QqProto"

    /** 旧协议 C2C 形状采样限频。 */
    private val c2cSeen = AtomicInteger(0)

    /** 「type 命中但骨架不符」采样限频，用于发现字段号漂移。 */
    private val driftSeen = AtomicInteger(0)

    /** 未识别 content.type 的采样：每种类型只落一行，总数封顶。 */
    private val unknownTypes = ConcurrentHashMap<Int, Boolean>()

    private val unknownTypeCount = AtomicInteger(0)

    // ---------------- 字段号 ----------------

    /** `RecallMessage{head=1, content=2, body=3}`。 */
    private const val MSG_HEAD = 1
    private const val MSG_CONTENT = 2
    private const val MSG_BODY = 3

    /** `Head{senderUid=2, receiverUid=6}` —— `senderUid` 是 2，不是 1。 */
    private const val HEAD_SENDER = 2
    private const val HEAD_RECEIVER = 6

    /** `Content{type=1, subtype=2, subSeq=3}`。 */
    private const val CONTENT_TYPE = 1
    private const val CONTENT_SUBTYPE = 2
    private const val CONTENT_SUB_SEQ = 3

    /** `Body{operation=2}`。 */
    private const val BODY_OPERATION = 2

    /** `C2COperation{infos=1}`。 */
    private const val C2C_INFOS = 1

    /** `C2CInfo{operatorUid=1, receiverUid=2, senderMsgSeq=3, msgId=4, msgTime=5, msgRandom=6, msgSeq=20}`。 */
    private const val C2C_OPERATOR = 1
    private const val C2C_RECEIVER = 2
    private const val C2C_SENDER_MSG_SEQ = 3
    private const val C2C_MSG_ID = 4
    private const val C2C_MSG_TIME = 5
    private const val C2C_MSG_RANDOM = 6
    private const val C2C_MSG_SEQ = 20

    /** `GroupOperation{peerId=4, info=11}`。 */
    private const val GROUP_PEER_ID = 4
    private const val GROUP_INFO = 11

    /** `GroupInfo{operatorUid=1, targets=3}`。 */
    private const val GROUP_INFO_OPERATOR = 1
    private const val GROUP_INFO_TARGETS = 3

    /** `GroupTarget{msgSeq=1, msgTime=2, msgRandom=3, senderUid=6}`。 */
    private const val TARGET_MSG_SEQ = 1
    private const val TARGET_MSG_TIME = 2
    private const val TARGET_MSG_RANDOM = 3
    private const val TARGET_SENDER = 6

    /** 未识别 type 的日志条数上限。 */
    private const val UNKNOWN_TYPE_LIMIT = 6

    // ---------------- 撤回类型码 ----------------

    /** 旧协议的 C2C 撤回。 */
    private const val TYPE_C2C = 0x210

    /** 旧协议的群撤回。 */
    private const val TYPE_GROUP = 0x2dc

    // ---------------- infoSyncPush 里的群成员变更码 ----------------

    private const val GROUP_OP_KIND = 0x7f
    private const val GROUP_OP_KICK = 0x52

    /** `group()` 要求 operation 前面有一段固定 7 字节前缀，解之前先切掉。 */
    private const val GROUP_PREFIX = 7

    // =====================================================================
    // 字段切分
    // =====================================================================

    /**
     * 一个已切好的字段。
     *
     * 存的是 `src` 上的偏移而不是字节：`onMsfPush` 热路径上一个包会被反复切十几层，
     * 每层都 `copyOfRange` 会让字节拷贝压过解析本身。要字节时才取。
     */
    class Field(
        internal val src: ByteArray,
        val number: Int,
        val wire: Int,
        internal val rawStart: Int,
        internal val rawEnd: Int,
        internal val payloadStart: Int,
        internal val payloadEnd: Int,
    ) {
        /** 含 tag 的原始字节。 */
        val raw: ByteArray
            get() = src.copyOfRange(rawStart, rawEnd)

        /** wire==2 时的内容段；其它 wire 给空数组 —— `child` 只认 wire==2，不会误取。 */
        val payload: ByteArray
            get() = if (payloadStart < 0) EMPTY else src.copyOfRange(payloadStart, payloadEnd)

        val payloadSize: Int
            get() = if (payloadStart < 0) 0 else payloadEnd - payloadStart

        /** 整段原样写进输出，不产生中间数组。 */
        internal fun writeRawTo(out: ByteArrayOutputStream) {
            out.write(src, rawStart, rawEnd - rawStart)
        }
    }

    /**
     * 按 tag 遍历整包。任一字段解析失败（截断、非法 wire、组未闭合）整体返回 null。
     *
     * 与宿主行为一致：`wire != 2` 的字段走 `skipField`，payload 给空数组而不是 null。
     */
    fun fields(bytes: ByteArray): List<Field>? = try {
        parse(bytes, 0, bytes.size)
    } catch (_: Throwable) {
        null
    }

    /** 在 `bytes[start, end)` 区间内切字段，区间外一个字节都不读。 */
    private fun parse(bytes: ByteArray, start: Int, end: Int): List<Field> {
        val reader = Reader(bytes, start, end)
        val out = ArrayList<Field>(8)
        while (!reader.atEnd()) {
            val fieldStart = reader.pos
            val tag = reader.readTag()
            val wire = tag and 7
            var payloadStart = -1
            var payloadEnd = -1
            if (wire == 2) {
                val length = reader.readVarint()
                if (length < 0 || length > reader.remaining()) {
                    throw IllegalStateException("truncated bytes")
                }
                payloadStart = reader.pos
                payloadEnd = payloadStart + length.toInt()
                reader.pos = payloadEnd
            } else if (!reader.skipField(tag)) {
                throw IllegalStateException("Unexpected end group")
            }
            out.add(Field(bytes, tag ushr 3, wire, fieldStart, reader.pos, payloadStart, payloadEnd))
        }
        return out
    }

    /**
     * 取最后一个 `number` 匹配且 wire==2 的字段的 payload。
     *
     * 从尾部往前找是宿主原样：同一字段被重复编码时，语义上后者生效。
     */
    fun child(bytes: ByteArray, number: Int): ByteArray? {
        val list = fields(bytes) ?: return null
        for (index in list.indices.reversed()) {
            val field = list[index]
            if (field.number == number && field.wire == 2) return field.payload
        }
        return null
    }

    /** 取全部 `number` 匹配且 wire==2 的 payload，保持原顺序。repeated 字段用。 */
    fun children(bytes: ByteArray, number: Int): List<ByteArray> {
        val list = fields(bytes) ?: return emptyList()
        val out = ArrayList<ByteArray>(4)
        for (field in list) {
            if (field.number == number && field.wire == 2) out.add(field.payload)
        }
        return out
    }

    /** 取最后一个 `number` 匹配且 wire==0 的 varint 值。 */
    fun scalar(bytes: ByteArray, number: Int): Long? = try {
        scalarOf(fields(bytes) ?: return null, number)
    } catch (_: Throwable) {
        null
    }

    /** 在已切好的字段表里取最后一个 `number` 匹配的 wire==2 内容段。 */
    private fun lastChildOf(list: List<Field>, number: Int): ByteArray? {
        for (index in list.indices.reversed()) {
            val field = list[index]
            if (field.number == number && field.wire == 2) return field.payload
        }
        return null
    }

    /** 在已切好的字段表里取最后一个 `number` 匹配的 wire==0 值，免掉再解析一遍。 */
    private fun scalarOf(list: List<Field>, number: Int): Long? {
        for (index in list.indices.reversed()) {
            val field = list[index]
            if (field.number == number && field.wire == 0) return varintOf(field)
        }
        return null
    }

    /** 从 `Field` 的 `src` 区间直接读 varint，不拷 raw。 */
    private fun varintOf(field: Field): Long = try {
        val reader = Reader(field.src, field.rawStart, field.rawEnd)
        reader.readTag()
        reader.readVarint()
    } catch (_: Throwable) {
        -1L
    }

    /** 把一个 length-delimited 字段重新编码成 `raw` 形态（含 tag 与长度前缀）。 */
    fun encoded(number: Int, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(payload.size + 8)
        writeVarint(out, ((number shl 3) or 2).toLong())
        writeVarint(out, payload.size.toLong())
        out.write(payload)
        return out.toByteArray()
    }

    /** 顺序拼接。 */
    fun join(parts: List<ByteArray>): ByteArray {
        var total = 0
        for (part in parts) total += part.size
        val out = ByteArrayOutputStream(total)
        for (part in parts) out.write(part)
        return out.toByteArray()
    }

    /**
     * 把 `bytes` 里所有 `number` 匹配的 wire==2 字段过一遍 [mapper]。
     *
     * 三种结果：
     * - 返回 null → 丢弃该字段，并**置 changed**（整包因此会重编码）；
     * - 与原子串相等 → 保留原 raw，changed 不变；
     * - 不等 → 用新值重编码，置 changed。
     *
     * 未命中的字段一律原 raw。changed 始终为假时返回入参本身（不是拷贝）。
     */
    fun rewriteChildren(bytes: ByteArray, number: Int, mapper: (ByteArray) -> ByteArray?): ByteArray {
        val list = fields(bytes) ?: return bytes
        var changed = false
        val out = ByteArrayOutputStream(bytes.size)
        for (field in list) {
            if (field.number != number || field.wire != 2) {
                field.writeRawTo(out)
                continue
            }
            val payload = field.payload
            val mapped = mapper(payload)
            if (mapped == null) {
                changed = true
                continue
            }
            if (mapped.contentEquals(payload)) {
                field.writeRawTo(out)
            } else {
                writeVarint(out, ((number shl 3) or 2).toLong())
                writeVarint(out, mapped.size.toLong())
                out.write(mapped)
                changed = true
            }
        }
        return if (changed) out.toByteArray() else bytes
    }

    /**
     * 把 `payload`（一条 `RecallMessage`）里的 operation 换成 `opBytes`。
     *
     * 层级是 `message.body(3).operation(2)`，两层都要走：直接把 operation 的 payload 填到
     * 3 号字段会丢掉内层 2 号字段的 tag 与长度前缀，整包会被内核当成损坏包丢掉。
     * 字段结构不合法返回 null。
     */
    fun rewriteOperation(payload: ByteArray, opBytes: ByteArray): ByteArray? {
        if (fields(payload) == null) return null
        val body = child(payload, MSG_BODY) ?: return null
        if (fields(body) == null) return null
        val newBody = rewriteChildren(body, BODY_OPERATION) { opBytes }
        return rewriteChildren(payload, MSG_BODY) { newBody }
    }

    /**
     * 识别「群成员被踢/退群」这类删人通知，返回受影响的 msgSeq。
     *
     * 路径：`child(bytes,1)` → `child(...,8)` → 校验 uid 与 `kind==0x7f` →
     * `child(bytes,2)` → 校验 `op==0x52` → `scalar(...,5)` 落在 `[1, 2^32)` 才是 msgSeq。
     */
    fun groupDeletionSequence(bytes: ByteArray, uid: String): Long? {
        val outer = child(bytes, 1) ?: return null
        val inner = child(outer, 8) ?: return null
        val peer = scalar(inner, 1)?.toString() ?: return null
        if (peer != uid) return null
        if (scalar(inner, 2) != GROUP_OP_KIND.toLong()) return null
        val op = child(bytes, 2) ?: return null
        if (scalar(op, 1) != GROUP_OP_KICK.toLong()) return null
        val seq = scalar(op, 5) ?: return null
        if (seq < 1L || seq >= 0x100000000L) return null
        return seq
    }

    // =====================================================================
    // 撤回元数据解码（对应 RecallMetadataDecoder 的三个方法）
    // =====================================================================

    /** `RecallMessage` 解码结果。 */
    class Message(
        val senderUid: String,
        val receiverUid: String,
        val type: Int,
        val subtype: Int,
        val subSeq: Int,
        val operation: ByteArray,
    )

    /** `C2CInfo` 解码结果。`msgSeq`/`senderMsgSeq` 在 proto 里是 int32，按无符号抬成 Long。 */
    class C2CInfo(
        val operatorUid: String,
        val receiverUid: String,
        val msgSeq: Long,
        val senderMsgSeq: Long,
        val msgId: Long,
        val msgTime: Long,
        val msgRandom: Long,
    )

    /** `GroupTarget` 解码结果。 */
    class Target(
        val msgSeq: Long,
        val senderUid: String,
        val msgTime: Long,
        val msgRandom: Long,
    )

    /** `GroupOperation` 解码结果。 */
    class Group(
        val peerId: Long,
        val operatorUid: String,
        val targets: List<Target>,
    )

    /** 一条撤回记录。群撤回 `group=true`；C2C 的 `operatorUid` 与 `senderUid` 同值。 */
    class Recall(
        val group: Boolean,
        val peerId: String,
        val msgSeq: Long,
        val operatorUid: String,
        val senderUid: String,
        val msgId: Long,
        val senderMsgSeq: Long,
        val msgTime: Long,
        val msgRandom: Long,
    )

    /** 一次解析的结果。`empty` 真表示整个 operation 已被抹掉。 */
    class Operation(
        val bytes: ByteArray,
        val recalls: List<Recall>,
        val empty: Boolean,
        val allowedGroupRecalls: Set<Pair<String, Long>>?,
    )

    /** 入口返回。[bytes] 与入参相同表示没有可用的改写结果，调用方按推送类型决定放行还是丢弃。 */
    class Result(
        val bytes: ByteArray,
        val recalls: List<Recall>?,
        val allowedGroupRecalls: Set<Pair<String, Long>>?,
        /**
         * 本包 type 确实命中撤回码、但结构没解出来。
         *
         * 与「普通聊天消息」区分开：后者占推送里绝大多数，不能因为没解出撤回就 dump 整包。
         */
        val recallCandidate: Boolean = false,
    )

    /**
     * 从已切好的字段表拼 `Message`。
     *
     * [content] / [contentFields] 可由调用方预先解析传进来 —— `msgPush` 为了分派已经解过一次
     * content，这里复用，避免同一个子串被切两遍。
     */
    private fun messageOf(
        list: List<Field>,
        content: ByteArray? = null,
        contentFields: List<Field>? = null,
    ): Message? {
        val head = lastChildOf(list, MSG_HEAD) ?: return null
        val contentBytes = content ?: lastChildOf(list, MSG_CONTENT) ?: return null
        val body = lastChildOf(list, MSG_BODY) ?: return null
        val fields = contentFields ?: fields(contentBytes) ?: return null
        return Message(
            senderUid = recallUid(child(head, HEAD_SENDER)),
            receiverUid = recallUid(child(head, HEAD_RECEIVER)),
            type = (scalarOf(fields, CONTENT_TYPE) ?: 0L).toInt(),
            subtype = (scalarOf(fields, CONTENT_SUBTYPE) ?: 0L).toInt(),
            subSeq = (scalarOf(fields, CONTENT_SUB_SEQ) ?: 0L).toInt(),
            operation = child(body, BODY_OPERATION) ?: EMPTY,
        )
    }

    fun c2cInfos(bytes: ByteArray): List<C2CInfo> {
        val out = ArrayList<C2CInfo>(4)
        for (info in children(bytes, C2C_INFOS)) {
            out.add(
                C2CInfo(
                    operatorUid = recallUid(child(info, C2C_OPERATOR)),
                    receiverUid = recallUid(child(info, C2C_RECEIVER)),
                    msgSeq = unsigned(info, C2C_MSG_SEQ),
                    senderMsgSeq = unsigned(info, C2C_SENDER_MSG_SEQ),
                    msgId = scalar(info, C2C_MSG_ID) ?: 0L,
                    msgTime = scalar(info, C2C_MSG_TIME) ?: 0L,
                    msgRandom = scalar(info, C2C_MSG_RANDOM) ?: 0L,
                ),
            )
        }
        return out
    }

    fun groupInfo(bytes: ByteArray): Group {
        val peerId = scalar(bytes, GROUP_PEER_ID) ?: 0L
        val info = child(bytes, GROUP_INFO)
        val operatorUid = recallUid(if (info == null) null else child(info, GROUP_INFO_OPERATOR))
        val targets = ArrayList<Target>(4)
        if (info != null) {
            for (raw in children(info, GROUP_INFO_TARGETS)) {
                targets.add(
                    Target(
                        msgSeq = unsigned(raw, TARGET_MSG_SEQ),
                        senderUid = recallUid(child(raw, TARGET_SENDER)),
                        msgTime = scalar(raw, TARGET_MSG_TIME) ?: 0L,
                        msgRandom = scalar(raw, TARGET_MSG_RANDOM) ?: 0L,
                    ),
                )
            }
        }
        return Group(peerId, operatorUid, targets)
    }

    // =====================================================================
    // 撤回识别（对应 operation / c2c / group 三个方法）
    // =====================================================================

    /** 判断 operation 的结构是否具备撤回所需的骨架字段。 */
    private fun hasRecallSkeleton(msg: Message): Boolean = when (msg.type) {
        TYPE_C2C -> c2cSkeleton(msg.operation)
        TYPE_GROUP -> groupSkeleton(msg.operation)
        else -> false
    }

    /** C2C 骨架：`operation.#1(wire2)` 里同时存在 `operatorUid(#1)` 与 `msgSeq(#20)`。 */
    private fun c2cSkeleton(operation: ByteArray): Boolean {
        val list = fields(operation) ?: return false
        for (field in list) {
            if (field.number != C2C_INFOS || field.wire != 2) continue
            val info = fields(field.payload) ?: continue
            if (lastChildOf(info, C2C_OPERATOR) == null) continue
            if (scalarOf(info, C2C_MSG_SEQ) == null) continue
            return true
        }
        return false
    }

    /** 群骨架：切掉 7 字节前缀后能解出 `peerId(#4)` 与 `info.operatorUid(#1)`。 */
    private fun groupSkeleton(operation: ByteArray): Boolean {
        if (operation.size <= GROUP_PREFIX) return false
        val list = fields(operation.copyOfRange(GROUP_PREFIX, operation.size)) ?: return false
        if (scalarOf(list, GROUP_PEER_ID) == null) return false
        val info = lastChildOf(list, GROUP_INFO) ?: return false
        val infoFields = fields(info) ?: return false
        return lastChildOf(infoFields, GROUP_INFO_OPERATOR) != null
    }

    /**
     * 判断整条 operation 是否为撤回包，是则解出坐标。
     * 只按 content.type 判定，subtype 随版本变化不可作准入条件；解不出目标时返回 null。
     */
    fun operation(payload: ByteArray, uid: String): Operation? = try {
        operationOf(fields(payload) ?: return null, uid)
    } catch (_: Throwable) {
        null
    }

    /** 从已切好的字段表识别撤回；content.type 不是撤回码时直接返回。 */
    private fun operationOf(list: List<Field>, uid: String): Operation? {
        val content = lastChildOf(list, MSG_CONTENT) ?: return null
        val contentFields = fields(content) ?: return null
        val type = scalarOf(contentFields, CONTENT_TYPE) ?: return null
        if (type != TYPE_C2C.toLong() && type != TYPE_GROUP.toLong()) return null
        val msg = messageOf(list, content, contentFields) ?: return null
        return if (msg.type == TYPE_C2C) c2c(msg, uid) else group(msg.operation, uid)
    }

    /**
     * C2C 撤回：摘除命中的 `infos` 字段并把剩余字段重新拼接。
     * 字段与 info 数量不一致时放弃改写；peer 依次取 operatorUid、receiverUid、消息头中非本人的一方。
     */
    private fun c2c(msg: Message, uid: String): Operation? {
        val infos = c2cInfos(msg.operation)
        val list = fields(msg.operation) ?: return null
        val c2cFields = ArrayList<Field>(infos.size)
        for (field in list) {
            if (field.number == C2C_INFOS && field.wire == 2) c2cFields.add(field)
        }
        if (c2cFields.size != infos.size) return null

        val removed = LinkedHashSet<Field>()
        val recalls = ArrayList<Recall>(infos.size)
        for (index in c2cFields.indices) {
            val field = c2cFields[index]
            val info = infos[index]
            val operator = info.operatorUid
            val receiver = info.receiverUid
            val peer = when {
                operator.isNotEmpty() && operator != uid -> operator
                receiver.isNotEmpty() && receiver != uid -> receiver
                else -> listOf(msg.senderUid, msg.receiverUid)
                    .firstOrNull { it.isNotEmpty() && it != uid } ?: ""
            }
            if (operator.isEmpty()) continue
            if (peer.isEmpty() || info.msgSeq <= 0L) continue
            removed.add(field)
            recalls.add(
                Recall(
                    group = false,
                    peerId = peer,
                    msgSeq = info.msgSeq,
                    operatorUid = operator,
                    senderUid = operator,
                    msgId = info.msgId,
                    senderMsgSeq = info.senderMsgSeq,
                    msgTime = info.msgTime,
                    msgRandom = info.msgRandom,
                ),
            )
        }
        if (recalls.isEmpty()) return null

        val kept = ArrayList<ByteArray>(list.size)
        for (field in list) {
            if (!removed.contains(field)) kept.add(field.raw)
        }
        return Operation(join(kept), recalls, removed.size == c2cFields.size, null)
    }

    /**
     * 群撤回：跳过 7 字节前缀后解析目标列表；目标数不一致时整包放弃。
     * 自己发起的撤回不吞包，只把允许撤回的坐标返回给调用方。
     */
    private fun group(operation: ByteArray, uid: String): Operation? {
        if (operation.size <= GROUP_PREFIX) return null
        val group = groupInfo(operation.copyOfRange(GROUP_PREFIX, operation.size))
        val operator = group.operatorUid
        if (group.peerId <= 0L || operator.isEmpty()) return null

        val peer = group.peerId.toString()
        val recalls = ArrayList<Recall>(group.targets.size)
        for (target in group.targets) {
            if (target.msgSeq == 0L) continue
            recalls.add(
                Recall(
                    group = true,
                    peerId = peer,
                    msgSeq = target.msgSeq,
                    operatorUid = operator,
                    senderUid = target.senderUid,
                    msgId = 0L,
                    senderMsgSeq = 0L,
                    msgTime = target.msgTime,
                    msgRandom = target.msgRandom,
                ),
            )
        }
        if (recalls.isEmpty()) return null
        if (recalls.size != group.targets.size) return null

        return if (operator == uid) {
            val allowed = LinkedHashSet<Pair<String, Long>>(recalls.size)
            for (recall in recalls) allowed.add(recall.peerId to recall.msgSeq)
            Operation(operation, recalls, false, allowed)
        } else {
            Operation(operation, recalls, true, null)
        }
    }

    // =====================================================================
    // 两个推送入口
    // =====================================================================

    /**
     * 把一包 protobuf 的顶层形状展开成可读串，只用于日志诊断。
     * 格式：`#1(w2,120B) #2(w0,1B)`；嵌套字段用 `#1{#3(w2,64B)}` 展开。
     */
    fun dumpShape(bytes: ByteArray, depth: Int = 2, maxFields: Int = 24): String = try {
        val list = fields(bytes) ?: return "unreadable(${bytes.size}B)"
        val sb = StringBuilder("size=${bytes.size}B fields=")
        appendShape(sb, list, depth, maxFields)
        sb.toString().trim()
    } catch (_: Throwable) {
        "dumpFailed(${bytes.size}B)"
    }

    private fun appendShape(sb: StringBuilder, list: List<Field>, depth: Int, maxFields: Int) {
        for ((index, field) in list.withIndex()) {
            if (index >= maxFields) {
                sb.append("…").append('+').append(list.size - maxFields)
                break
            }
            sb.append('#').append(field.number).append("(w").append(field.wire)
            if (field.wire == 0) {
                // varint 把值打出来，type/subtype/msgSeq 这类字段号漂移才看得出来
                sb.append(",v=").append(varintOf(field))
            } else {
                sb.append(',').append(field.payloadSize).append("B")
            }
            sb.append(')')
            if (depth > 0 && field.wire == 2 && field.payloadSize in 2..4096) {
                val nested = try {
                    parse(field.src, field.payloadStart, field.payloadEnd)
                } catch (_: Throwable) {
                    null
                }
                if (nested != null) {
                    sb.append('{')
                    appendShape(sb, nested, depth - 1, 16)
                    sb.append('}')
                }
            }
            sb.append(' ')
        }
    }

    /**
     * 把字节转成紧凑 hex，用于抓原始报文。
     *
     * 单条 logcat 上限约 4000 字符，[limit] 默认 900 字节（1800 hex 字符）留足余量。
     * 超出部分截断并标注剩余字节数 —— 截断位置本身也是信息（前段结构够定位字段号）。
     */
    fun hex(bytes: ByteArray, limit: Int = 900): String {
        val size = minOf(bytes.size, limit)
        val sb = StringBuilder(size * 2 + 24)
        for (index in 0 until size) {
            val value = bytes[index].toInt() and 0xFF
            sb.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
        }
        if (bytes.size > size) sb.append("…+").append(bytes.size - size).append('B')
        return sb.toString()
    }

    private const val HEX = "0123456789abcdef"

    /** 未识别 type 各落一行形状，换版本后据此核对撤回码。 */
    private fun logUnknownType(type: Int, content: ByteArray) {
        if (unknownTypeCount.get() >= UNKNOWN_TYPE_LIMIT) return
        if (unknownTypes.putIfAbsent(type, true) != null) return
        if (unknownTypeCount.incrementAndGet() > UNKNOWN_TYPE_LIMIT) return
        XLog.i(TAG, "MsgPush 未识别 类型 $type，长度=${content.size}")
        XLog.sample(TAG) { "MsgPush 类型 $type：${dumpShape(content, 2, 12)}" }
    }

    /**
     * `trpc.msg.olpush.OlPushService.MsgPush` 的撤回处理。
     *
     * 支持两种报文：`content.type == 82` 的独立撤回包直接吞包；`content.type == 0x210/0x2dc`
     * 的旧协议从 `body.operation` 抹除命中项后回写。都不命中时原包返回。
     */
    fun msgPush(bytes: ByteArray, uid: String): Result {
        val list = fields(bytes) ?: return Result(bytes, null, null)
        var hit: Field? = null
        var hits = 0
        for (field in list) {
            if (field.number == 1 && field.wire == 2) {
                hit = field
                hits++
            }
        }
        if (hits != 1 || hit == null) return Result(bytes, null, null)

        // 顶层只切这一次，往下全靠偏移视图；同一段字节不再被反复 copyOfRange。
        val inner = fields(hit.payload) ?: return Result(bytes, null, null)
        val content = lastChildOf(inner, MSG_CONTENT) ?: return Result(bytes, null, null)
        val contentFields = fields(content) ?: return Result(bytes, null, null)
        val type = scalarOf(contentFields, CONTENT_TYPE) ?: return Result(bytes, null, null)

        // 普通聊天消息也带 content/body，type 不是撤回码就在这里止步。
        if (type != TYPE_C2C.toLong() && type != TYPE_GROUP.toLong()) {
            logUnknownType(type.toInt(), content)
            return Result(bytes, null, null)
        }

        val msg = messageOf(inner, content, contentFields)
            ?: return Result(bytes, null, null, false)
        val op = if (msg.type == TYPE_C2C) c2c(msg, uid) else group(msg.operation, uid)
        if (op == null) {
            // 普通聊天消息的 type 也是 0x210/0x2dc，`c2c`/`group` 解不出东西就返回 null。
            // 用骨架判定把「形状不对」和「形状对但字段号漂了」分开，只有后者才值得 dump。
            val candidate = hasRecallSkeleton(msg)
            if (!candidate) {
                val seen = driftSeen.getAndIncrement()
                if (seen < 1) {
                    XLog.i(TAG, "类型 ${msg.type} 未命中撤回骨架，长度=${msg.operation.size}")
                    XLog.sample(TAG) { "撤回骨架：${dumpShape(msg.operation, 3, 16)}" }
                }
            }
            return Result(bytes, null, null, candidate)
        }

        // 旧协议 C2C 的字段映射尚无 dump 佐证（`C2C_MSG_ID` 取到的可能是随机量），
        // 前两包落一次 operation 形状，用来校对固定字段号。必须放在下面几个 return 之前。
        if (msg.type == TYPE_C2C) {
            val seen = c2cSeen.getAndIncrement()
            if (seen < 2) {
                XLog.sample(TAG) { "类型 0x210 形状：${dumpShape(msg.operation, 3, 20)}；原始：${hex(msg.operation, 300)}" }
            }
        }

        if (op.recalls.isEmpty()) return Result(bytes, null, op.allowedGroupRecalls)
        if (op.empty) return Result(bytes, op.recalls, null)

        val rewritten = rewriteOperation(hit.payload, op.bytes) ?: return Result(bytes, null, null)
        val parts = ArrayList<ByteArray>(list.size)
        for (field in list) {
            parts.add(if (field === hit) encoded(1, rewritten) else field.raw)
        }
        return Result(join(parts), op.recalls, op.allowedGroupRecalls)
    }

    /**
     * `trpc.msg.register_proxy.RegisterProxy.InfoSyncPush` 的撤回处理。
     *
     * 从不吞包：撤回藏在两层 8 号字段内，只抹除命中的内层字段；7 号字段中的群成员变更
     * 按允许撤回集合、本包撤回坐标与 [callback] 三者判定是否抹除。
     */
    fun infoSyncPush(bytes: ByteArray, uid: String, callback: (String, Long) -> Boolean): Result {
        val top = fields(bytes) ?: return Result(bytes, null, null)
        // 撤回在两层 #8、成员变动在 #7，两者都不存在时直接放行。
        var hasSync = false
        var hasGroup = false
        for (field in top) {
            if (field.wire != 2) continue
            if (field.number == SYNC_OUTER) {
                hasSync = true
            } else if (field.number == GROUP_PAYLOAD) {
                hasGroup = true
            }
        }
        if (!hasSync && !hasGroup) return Result(bytes, null, null)

        val recalls = ArrayList<Recall>(4)
        val allowed = LinkedHashSet<Pair<String, Long>>(4)

        val step1 = if (hasSync) {
            rewriteChildren(bytes, SYNC_OUTER) { payload ->
                rewriteChildren(payload, SYNC_INNER) { inner ->
                    // 同一个子串只切一次：operationOf 直接用已切好的字段表。
                    val innerFields = fields(inner) ?: return@rewriteChildren inner
                    val op = operationOf(innerFields, uid) ?: return@rewriteChildren inner
                    op.allowedGroupRecalls?.let { allowed.addAll(it) }
                    if (op.empty) {
                        recalls.addAll(op.recalls)
                        return@rewriteChildren null
                    }
                    val rewritten = rewriteOperation(inner, op.bytes) ?: return@rewriteChildren inner
                    recalls.addAll(op.recalls)
                    rewritten
                }
            }
        } else {
            bytes
        }

        if (!hasGroup) return Result(step1, recalls, null)

        // 只把「不在 allowed 里的群撤回」当提示项，再收它们的坐标用于第二段抹除。
        val tips = ArrayList<Recall>(recalls.size)
        for (recall in recalls) {
            if (!recall.group || !allowed.contains(recall.peerId to recall.msgSeq)) tips.add(recall)
        }
        val recallKeys = HashSet<Pair<String, Long>>(tips.size)
        for (recall in tips) {
            if (recall.group) recallKeys.add(recall.peerId to recall.msgSeq)
        }

        val step2 = rewriteChildren(step1, GROUP_PAYLOAD) { payload ->
            val seq = scalar(payload, GROUP_PAYLOAD_PEER)?.takeIf { it > 0L }
                ?: return@rewriteChildren payload
            val peer = seq.toString()
            rewriteChildren(payload, GROUP_DELETION) { inner ->
                val deleted = groupDeletionSequence(inner, peer) ?: return@rewriteChildren inner
                val key = peer to deleted
                when {
                    allowed.contains(key) -> inner
                    recallKeys.contains(key) -> null
                    callback(peer, deleted) -> null
                    else -> inner
                }
            }
        }

        return Result(step2, recalls, null)
    }

    /** `infoSyncPush` 的两层同步字段：外层 #8 → 内层 #8 才是 `RecallMessage`。 */
    private const val SYNC_OUTER = 8
    private const val SYNC_INNER = 8

    /** `infoSyncPush` 的群成员变动字段：#7 里带 peerId(#3)，#6 里带删人通知。 */
    private const val GROUP_PAYLOAD = 7
    private const val GROUP_PAYLOAD_PEER = 3
    private const val GROUP_DELETION = 6

    // =====================================================================
    // 字节工具
    // =====================================================================

    private val EMPTY = ByteArray(0)

    /**
     * proto 里 `msgSeq` 一类字段声明成 int32，走 wire 0 的 varint。宿主解码后先按有符号
     * int 处理再 `and 0xffffffff` 抬成无符号 Long，这里保持一致。
     */
    private fun unsigned(bytes: ByteArray, number: Int): Long {
        val value = scalar(bytes, number) ?: return 0L
        return value and 0xFFFFFFFFL
    }

    /**
     * uid 在包里是 UTF-8 原始字节，不做长度前缀。解不出来给空串（宿主同样吞异常给 ""）。
     */
    private fun recallUid(bytes: ByteArray?): String {
        if (bytes == null || bytes.isEmpty()) return ""
        return try {
            String(bytes, Charsets.UTF_8)
        } catch (_: Throwable) {
            ""
        }
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var current = value
        while (true) {
            if (current and 0x7FL.inv() == 0L) {
                out.write(current.toInt())
                return
            }
            out.write(((current and 0x7F) or 0x80).toInt())
            current = current ushr 7
        }
    }

    /**
     * 只读游标。`[pos, end)` 为读取窗口，窗口外一个字节不碰 —— 子串用偏移传入，不再拷贝。
     */
    private class Reader(private val data: ByteArray, var pos: Int = 0, private val end: Int = data.size) {

        fun atEnd(): Boolean = pos >= end

        fun remaining(): Int = end - pos

        fun readTag(): Int = readVarint().toInt()

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                if (pos >= end) throw IllegalStateException("truncated varint")
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                if (shift > 63) throw IllegalStateException("varint too long")
            }
        }

        fun readBytes(): ByteArray {
            val length = readVarint()
            if (length < 0 || length > remaining()) throw IllegalStateException("truncated bytes")
            val out = data.copyOfRange(pos, pos + length.toInt())
            pos += length.toInt()
            return out
        }

        /**
         * 跳过非 length-delimited 字段。wire 3/4 是已废弃的组，按层数配对跳过。
         */
        fun skipField(tag: Int): Boolean {
            when (tag and 7) {
                0 -> readVarint()
                1 -> advance(8)
                2 -> advance(readVarint().toInt())
                3 -> {
                    var depth = 1
                    while (depth > 0) {
                        if (atEnd()) return false
                        val inner = readTag()
                        when (inner and 7) {
                            0 -> readVarint()
                            1 -> advance(8)
                            2 -> advance(readVarint().toInt())
                            3 -> depth++
                            4 -> depth--
                            else -> return false
                        }
                    }
                }
                4 -> return false
                5 -> advance(4)
                else -> return false
            }
            return true
        }

        private fun advance(count: Int) {
            if (count < 0 || count > remaining()) throw IllegalStateException("truncated field")
            pos += count
        }
    }
}
