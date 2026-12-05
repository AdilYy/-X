package com.x.feature.wechat

/** 微信转账确认请求的完整构造签名。 */
internal object TransferOperationFactory {
    fun create(type: Class<*>, transfer: TransferMessageInfo, talker: String): Any? {
        val group = talker.takeIf { it.endsWith("@chatroom") || it.endsWith("@im.chatroom") }.orEmpty()
        val common = arrayOf<Any?>(transfer.transactionId, transfer.transferId, transfer.totalFee, "confirm", transfer.payer, transfer.invalidTime)
        val tails = listOf(
                arrayOf<Any?>("", group, 0, "", null, 0L, "", transfer.transferAttach),
                arrayOf<Any?>(group, 0, "", null, 0L, "", transfer.transferAttach),
                arrayOf<Any?>("", group, 0, null, 0L, "", transfer.transferAttach),
                arrayOf<Any?>(group, 0, null, 0L, "", transfer.transferAttach),
                arrayOf<Any?>("", group, 0, null, 0L, ""),
                arrayOf<Any?>(group, 0, null, 0L, ""),
                arrayOf<Any?>("", group, 0, null), arrayOf<Any?>(group, 0, null))
        for (tail in tails) {
            val args = common.plus(elements = tail)
            val ctor = type.declaredConstructors.singleOrNull { candidate ->
                candidate.parameterTypes.size == args.size && candidate.parameterTypes.withIndex().all { (index, parameter) ->
                    when (args[index]) {
                        null -> Map::class.java.isAssignableFrom(parameter)
                        is Int -> parameter == Integer.TYPE || parameter == Int::class.javaObjectType
                        is Long -> parameter == java.lang.Long.TYPE || parameter == Long::class.javaObjectType
                        else -> parameter == String::class.java
                    }
                }
            } ?: continue
            return ctor.apply { isAccessible = true }.newInstance(*args)
        }
        return null
    }
}
