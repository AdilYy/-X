package com.x.diagnostics

/**
 * 一条适配问题：目标没定位到、候选分不出主次、依赖阻塞，或功能因缺目标降级。
 *
 * <p>同一份数据既用来在弹窗里逐条展示，也用来拼「复制诊断」的全文，
 * 所以除了 id 还要带上状态、中文名和具体说明。</p>
 */
data class AdaptationIssue(
        /** 目标 id 或功能 id。 */
        val id: String,
        /** 状态文字，例如「缺失」「阻塞」「降级」「安装失败」。 */
        val state: String,
        /** 具体说明：探针结论、依赖目标、未安装原因。 */
        val detail: String,
        /** 预期内的问题（可选缺失）：不影响功能，不计入待修数。 */
        val expected: Boolean = false,
        /** id 对应的中文名：功能 id 是功能名，目标 id 是受影响的功能。 */
        val name: String = ""
) {

    companion object {

        /** 记录之间用换行分隔，字段之间用制表符分隔。 */
        private const val RECORD = '\n'
        private const val FIELD = '\t'

        /** 编码成文本，供宿主配置跨重启保存。 */
        fun encode(issues: List<AdaptationIssue>): String =
                issues.joinToString(RECORD.toString()) { issue ->
                    (if (issue.expected) "1" else "0") + FIELD + FieldText.escape(issue.id) +
                            FIELD + FieldText.escape(issue.state) +
                            FIELD + FieldText.escape(issue.detail) +
                            FIELD + FieldText.escape(issue.name)
                }

        /** 解码；坏行只丢这一条，不连累整份明细。 */
        fun decode(text: String): List<AdaptationIssue> {
            if (text.isEmpty()) return emptyList()
            val issues = ArrayList<AdaptationIssue>()
            for (line in text.split(RECORD)) {
                if (line.isEmpty()) continue
                val parts = line.split(FIELD)
                if (parts.size < 4) continue
                issues.add(
                        AdaptationIssue(
                                id = FieldText.unescape(parts[1]),
                                state = FieldText.unescape(parts[2]),
                                detail = FieldText.unescape(parts[3]),
                                expected = parts[0] == "1",
                                name = parts.getOrNull(4)?.let(FieldText::unescape).orEmpty()
                        )
                )
            }
            return issues
        }
    }
}

/** 单行字段的转义：换行、制表符和反斜杠都不能直接落进配置文本。 */
internal object FieldText {

    fun escape(value: String): String {
        val out = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '\\' -> out.append("\\\\")
                '\t' -> out.append("\\t")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    fun unescape(value: String): String {
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val ch = value[index]
            if (ch == '\\' && index + 1 < value.length) {
                when (value[index + 1]) {
                    '\\' -> out.append('\\')
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    else -> out.append(value[index + 1])
                }
                index += 2
                continue
            }
            out.append(ch)
            index++
        }
        return out.toString()
    }
}
