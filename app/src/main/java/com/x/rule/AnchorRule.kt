package com.x.rule

/**
 * 派生条件：用已经解析到的上游目标反推本目标。
 *
 * 混淆名只从上游现场取，不写进规则，宿主改名后仍然成立。
 */
data class DeriveSpec(
        /** 上游目标 id，例如 tablet_pad_check。 */
        val from: String,
        /** 派生方式：invoke（调用上游方法）、paramReturnType（参数类型取上游返回类）、invokeReturnType（调用上游返回类的指定形状方法）。 */
        val use: String,
        /** 派生后目标自身的参数个数，缺省沿用原规则。 */
        val paramCount: Int? = null,
        /** 派生后目标自身的返回类型，缺省沿用原规则。 */
        val returnType: String? = null,
        /** 被调方法的参数个数，仅 invokeReturnType 使用。 */
        val invokeParamCount: Int? = null,
        /** 被调方法的返回类型，仅 invokeReturnType 使用。 */
        val invokeReturnType: String? = null
)

/** 锚点规则。 */
data class AnchorRule(
        val id: String,
        /** 目标中文名，界面明细和诊断文本里跟在 id 后面。 */
        val name: String = "",
        val strings: List<String> = emptyList(),
        val exactStrings: Boolean = false,
        val classStrings: List<String> = emptyList(),
        val invokes: List<String> = emptyList(),
        /** 方法体访问过的字段类型描述符，与其它条件同时成立。 */
        val usingFields: List<String> = emptyList(),
        /** 备选证据组，任一组成立即可，用来在改名或改文案后仍有命中项。 */
        val anyOf: List<AnchorRule> = emptyList(),
        /** 排除条件，命中任一组的候选直接丢弃。 */
        val noneOf: List<AnchorRule> = emptyList(),
        val methodName: String? = null,
        val paramCount: Int? = null,
        val returnType: String? = null,
        val packagePrefix: String? = null,
        /** 目标种类：`class` 表示目标是类，缺省为方法。 */
        val kind: String? = null,
        val all: Boolean = false,
        val minVersionCode: Int? = null,
        val maxVersionCode: Int? = null,
        val paramTypes: List<String>? = null,
        /** 方法侧完整条件，与顶层简写字段同时成立。 */
        val methodShape: MethodShape? = null,
        /** 类侧完整条件，`kind` 为 `class` 时使用。 */
        val classShape: ClassShape? = null,
        /** 用上游目标反推的派生条件。 */
        val derive: DeriveSpec? = null
) {
    fun usable(): Boolean = id.isNotBlank() &&
            (methodName != null || strings.isNotEmpty() || classStrings.isNotEmpty() ||
                    invokes.isNotEmpty() || usingFields.isNotEmpty() || anyOf.isNotEmpty() ||
                    methodShape?.isEmpty() == false || classShape?.isEmpty() == false ||
                    derive != null)

    /** 是否适用于该宿主版本，无版本字段视为全版本。 */
    fun matches(versionCode: Long): Boolean =
            (minVersionCode == null || versionCode >= minVersionCode.toLong()) &&
                    (maxVersionCode == null || versionCode <= maxVersionCode.toLong())

    /** 按顺序匹配完整参数类型。 */
    fun matchesParameters(types: List<String>): Boolean = paramTypes == null ||
            paramTypes.map(::normalizedTypeName) == types.map(::normalizedTypeName)
}

/** 按宿主版本选择每个目标的适用规则。 */
fun RuleSet.filterByVersion(versionCode: Long?): RuleSet = selectForVersion(versionCode).ruleSet

/** 规则集。 */
data class RuleSet(
        val schemaVersion: Int,
        val hostId: String,
        val rulesVersion: Int,
        val origin: String,
        val rules: List<AnchorRule>,
        val signature: String? = null,
        val conflictIds: Set<String> = emptySet()
) {
    companion object {
        fun empty(hostId: String): RuleSet =
                RuleSet(1, hostId, 0, "empty", emptyList(), null)
    }
}
