package com.x.adapt

import com.x.rule.AnchorRule
import com.x.rule.DeriveSpec
import com.x.rule.RuleSet
import com.x.dex.AnchorResolver
import java.lang.reflect.Method
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 规则到目标定义的翻译：两个宿主共用同一套构建逻辑。 */
class RuleTargetSpecsTest {

    private class HostMethods {
        fun source(): Boolean = true
        fun target(): Boolean = true
    }

    private class DerivedResolver(
            private val source: Method,
            private val target: Method
    ) : AnchorResolver {
        val requests = mutableListOf<String>()

        override fun resolve(rule: AnchorRule, loader: ClassLoader): Method? =
                resolveAll(rule, loader).firstOrNull()

        override fun resolveAll(rule: AnchorRule, loader: ClassLoader): List<Method> {
            requests.add(rule.id)
            return when {
                rule.id == "source" -> listOf(source)
                rule.id.startsWith("derived#d") -> listOf(target)
                else -> emptyList()
            }
        }
    }

    private fun ruleSet(vararg rules: AnchorRule): RuleSet =
            RuleSet(1, "qq", 1, "test", rules.toList())

    @Test
    fun `同 id 的多条规则合并成一个目标的多个候选`() {
        val registry = RuleTargetSpecs.registry(ruleSet(
                AnchorRule(id = "a", name = "目标", methodName = "old"),
                AnchorRule(id = "a", name = "目标", methodName = "current")
        ))

        val spec = registry.specifications().single()
        assertEquals(2, spec.locators.size)
    }

    @Test
    fun `必需目标与可选目标按调用方给出的 id 区分`() {
        val registry = RuleTargetSpecs.registry(
                ruleSet(
                        AnchorRule(id = "required", name = "必需", methodName = "m"),
                        AnchorRule(id = "optional", name = "可选", methodName = "n")
                ),
                setOf("required")
        )

        val specs = registry.specifications().associateBy { it.id }
        assertTrue(specs.getValue("required").required)
        assertFalse(specs.getValue("optional").required)
    }

    @Test
    fun `没有定位条件的规则不注册成目标`() {
        val registry = RuleTargetSpecs.registry(ruleSet(
                AnchorRule(id = "shape_only", name = "只有形状", paramCount = 0, returnType = "void"),
                AnchorRule(id = "named", name = "有方法名", methodName = "m")
        ))

        assertEquals(setOf("named"), registry.specifications().map { it.id }.toSet())
    }

    @Test
    fun `单项补解析派生目标时先解析上游`() {
        val methods = HostMethods::class.java
        val source = methods.getDeclaredMethod("source")
        val target = methods.getDeclaredMethod("target")
        val resolver = DerivedResolver(source, target)
        val registry = RuleTargetSpecs.registry(ruleSet(
                AnchorRule(
                        id = "derived", name = "派生目标", paramCount = 0, returnType = "boolean",
                        derive = DeriveSpec("source", "invoke", paramCount = 0, returnType = "boolean")
                ),
                AnchorRule(id = "source", name = "上游目标", methodName = "source")
        ))

        val resolved = registry.resolve(ResolveContext(requireNotNull(methods.classLoader), resolver), setOf("derived"))

        assertTrue(resolved.isResolved("derived"))
        assertEquals(2, resolver.requests.size)
        assertEquals("source", resolver.requests.first())
        assertTrue(resolver.requests.last().startsWith("derived#d"))
    }
}
