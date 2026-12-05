package com.x.feature.wechat

internal data class TransferMessageInfo(val transactionId: String, val transferId: String, val totalFee: Int,
                                       val payer: String, val receiver: String, val invalidTime: Int,
                                       val paySubtype: String, val transferAttach: String) {
    val pending: Boolean get() = paySubtype.isBlank() || paySubtype in setOf("1", "7", "21", "27")
}

/** 待领取转账 XML 的金额与身份。 */
internal object TransferMessageParser {
    fun parse(content: String?, fallbackPayer: String): TransferMessageInfo? {
        if (content.isNullOrBlank() || !MessageXml.isTransfer(content)) return null
        fun tag(vararg keys: String): String = keys.firstNotNullOfOrNull { MessageXml.xmlTag(content, it).takeIf(String::isNotBlank) }.orEmpty()
        val transaction = tag("transcationid", "transactionid", "transaction_id")
        val id = tag("transferid", "transfer_id", "trans_id")
        val payer = tag("payer_username", "payerusername", "fromusername").ifBlank { fallbackPayer }
        val fee = tag("total_fee", "feederval").toIntOrNull() ?: MessageXml.amountInputToFen(MessageXml.transferAmountYuan(content))
                ?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt() ?: return null
        if (transaction.isBlank() || id.isBlank() || payer.isBlank() || fee <= 0) return null
        return TransferMessageInfo(transaction, id, fee, payer, tag("receiver_username", "receiverusername", "tousername"),
                tag("invalidtime").toIntOrNull() ?: 0, tag("paysubtype"), tag("transfer_attach", "transferattach"))
    }
}
