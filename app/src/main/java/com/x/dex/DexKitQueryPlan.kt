package com.x.dex

import com.x.rule.AnchorRule

/** 可复用的字符串查询条件。 */
internal data class DexStringSeed(val strings: List<String>, val exact: Boolean = false) {
    companion object {
        fun of(strings: List<String>, exact: Boolean = false): DexStringSeed =
                DexStringSeed(strings.distinct().sorted(), exact)
    }
}

/** 本轮待扫描规则的批量字符串查询。 */
internal class DexKitQueryPlan(rules: List<AnchorRule>) {

    /** 备选证据组的字符串种子也要一起预取，否则每组都要单独扫一遍全 dex。 */
    private fun expand(rule: AnchorRule): Sequence<AnchorRule> =
            sequenceOf(rule) + rule.anyOf.asSequence().flatMap { expand(it) }

    private val flattened: List<AnchorRule> = rules.flatMap { expand(it).toList() }

    val methods: Map<DexStringSeed, String> = flattened.asSequence()
            .filter { it.strings.isNotEmpty() }
            .map { DexStringSeed.of(it.strings, it.exactStrings) }
            .distinct().withIndex().associate { it.value to "m${it.index}" }

    val classes: Map<DexStringSeed, String> = flattened.asSequence()
            .filter { it.classStrings.isNotEmpty() }
            .map { DexStringSeed.of(it.classStrings) }
            .distinct().withIndex().associate { it.value to "c${it.index}" }
}
