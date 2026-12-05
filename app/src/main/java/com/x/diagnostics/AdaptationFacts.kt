package com.x.diagnostics

/**
 * 适配结论的结构化事实：弹窗按行展示，复制诊断仍用整段文本。
 *
 * <p>和明细一样要跨进程保存，所以只放单行的标题与值。</p>
 */
data class AdaptationFacts(val rows: List<Row>) {

    /** 一行事实。 */
    data class Row(val title: String, val value: String)

    /** 编码成文本，供宿主配置跨重启保存。 */
    fun encode(): String = rows.joinToString("\n") { row ->
        FieldText.escape(row.title) + '\t' + FieldText.escape(row.value)
    }

    companion object {

        /** 没有事实：调用方退回整段正文。 */
        val EMPTY: AdaptationFacts = AdaptationFacts(emptyList())

        /** 解码；坏行只丢这一条。 */
        fun decode(text: String): AdaptationFacts {
            if (text.isEmpty()) return EMPTY
            val rows = ArrayList<Row>()
            for (line in text.split('\n')) {
                if (line.isEmpty()) continue
                val parts = line.split('\t')
                if (parts.size < 2) continue
                rows.add(Row(FieldText.unescape(parts[0]), FieldText.unescape(parts[1])))
            }
            return if (rows.isEmpty()) EMPTY else AdaptationFacts(rows)
        }
    }
}
