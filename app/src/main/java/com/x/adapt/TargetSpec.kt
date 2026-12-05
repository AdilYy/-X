package com.x.adapt

/**
 * 一个语义目标的定义：叫什么、怎么找、怎么校验、依赖谁。
 *
 * ID 用语义名（revoke_entry、message_insert），混淆名只出现在定位器参数里。
 */
class TargetSpec<T : Any>(
        val id: String,
        val kind: TargetKind,
        val locators: List<Locator<T>>,
        val validator: Validator<T> = Validator.always(),
        /** 缺失是否阻断依赖它的功能。 */
        val required: Boolean = true,
        /** 天然对应多个成员时全部交付，多个候选不算歧义。 */
        val multi: Boolean = false,
        val dependencies: List<String> = emptyList(),
        /** 目标中文名，缺省为空时界面只显示 id。 */
        val label: String = ""
) {

    /** 首选定位器的来源。 */
    val primarySource: ResolutionSource
        get() = locators.firstOrNull()?.let { ResolutionSource.of(it.id) } ?: ResolutionSource.NONE

    /** 首选定位器写死的宿主名。 */
    val primaryLiterals: List<String>
        get() = locators.firstOrNull()?.literals ?: emptyList()

    /** 通配调用时的校验入口。 */
    @Suppress("UNCHECKED_CAST")
    fun accept(member: Any?): Boolean {
        if (member == null) return false
        return try {
            validator.test(member as T)
        } catch (_: ClassCastException) {
            false
        }
    }

    /** 目标定义构造器。 */
    class Builder<T : Any>(private val id: String, private val kind: TargetKind) {

        private val locators = ArrayList<Locator<T>>()
        private val dependencies = ArrayList<String>()
        private var validator: Validator<T> = Validator.always()
        private var required = true
        private var multi = false
        private var label = ""

        /** 按优先级追加定位器。 */
        fun locator(locator: Locator<T>): Builder<T> = apply { locators.add(locator) }

        /** 设置目标中文名。 */
        fun label(text: String): Builder<T> = apply { label = text.trim() }

        /** 设置结构校验。 */
        fun validator(validator: Validator<T>): Builder<T> = apply { this.validator = validator }

        /** 声明依赖的目标。 */
        fun dependsOn(vararg ids: String): Builder<T> = apply {
            ids.filter { it.isNotBlank() }.forEach { dependencies.add(it.trim()) }
        }

        /** 缺失只降级，不判定为失败。 */
        fun optional(): Builder<T> = apply { required = false }

        /** 全部候选一起交付。 */
        fun many(): Builder<T> = apply { multi = true }

        /** 构建目标。 */
        fun build(): TargetSpec<T> {
            require(id.isNotBlank()) { "目标 id 不能为空" }
            require(locators.isNotEmpty()) { "目标没有定位器: $id" }
            return TargetSpec(
                    id.trim(), kind, locators.toList(), validator, required, multi,
                    dependencies.toList(), label
            )
        }
    }

    companion object {
        /** 创建构造器。 */
        fun <T : Any> builder(id: String, kind: TargetKind): Builder<T> = Builder(id, kind)
    }
}
