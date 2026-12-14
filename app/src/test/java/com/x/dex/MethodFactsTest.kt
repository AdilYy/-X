package com.x.dex

import com.x.rule.AccessFlag
import com.x.rule.AnchorRule
import com.x.rule.MatchMode
import com.x.rule.MatchPattern
import com.x.rule.MethodRef
import com.x.rule.MethodShape
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 索引数据侧的条件核对与引擎 matcher 同口径。 */
class MethodFactsTest {

    private fun rule(
            strings: List<String> = listOf("MicroMsg.Test"),
            invokes: List<String> = emptyList(),
            anyOf: List<AnchorRule> = emptyList(),
            shape: MethodShape? = null
    ) = AnchorRule(id = "t", strings = strings, invokes = invokes, anyOf = anyOf, methodShape = shape)

    private fun matches(rule: AnchorRule, name: String = "a", paramCount: Int = 0,
                        paramTypes: List<String> = emptyList(), returnType: String = "void",
                        descriptor: String = "Lx/a;->a()V", accessFlags: Int = 0) =
            MethodFacts.matches(rule, name, paramCount, paramTypes, returnType, descriptor, accessFlags)

    @Test
    fun `单字符串加索引字段可以离线判定`() {
        assertTrue(MethodFacts.filterable(rule(shape = MethodShape(name = MatchPattern("a")))))
        assertTrue(MethodFacts.filterable(AnchorRule(id = "t", strings = listOf("s"), methodName = "a")))
    }

    @Test
    fun `多字符串与调用字段交回引擎`() {
        assertFalse(MethodFacts.filterable(rule(strings = listOf("a", "b"))))
        assertFalse(MethodFacts.filterable(rule(invokes = listOf("Lx/a;->b()V"))))
        assertFalse(MethodFacts.filterable(rule(anyOf = listOf(AnchorRule(id = "u", strings = listOf("c"))))))
        assertFalse(MethodFacts.filterable(rule(shape = MethodShape(invokes = listOf(MethodRef(name = MatchPattern("b")))))))
        assertFalse(MethodFacts.filterable(rule(shape = MethodShape(declaredClass = MatchPattern("x.a")))))
        assertFalse(MethodFacts.filterable(rule(shape = MethodShape(usingStrings = listOf(MatchPattern("s"))))))
        assertFalse(MethodFacts.filterable(AnchorRule(id = "t", strings = listOf("s"), classShape = com.x.rule.ClassShape())))
    }

    @Test
    fun `名字与参数条件逐项核对`() {
        val base = AnchorRule(id = "t", strings = listOf("s"), methodName = "a", paramCount = 2,
                paramTypes = listOf("Ljava/lang/String;", "int"), returnType = "Lcom/x/B;")
        assertTrue(matches(base, name = "a", paramCount = 2,
                paramTypes = listOf("java.lang.String", "int"), returnType = "com.x.B"))
        assertFalse(matches(base, name = "b", paramCount = 2,
                paramTypes = listOf("java.lang.String", "int"), returnType = "com.x.B"))
        assertFalse(matches(base, name = "a", paramCount = 1,
                paramTypes = listOf("java.lang.String", "int"), returnType = "com.x.B"))
        assertFalse(matches(base, name = "a", paramCount = 2,
                paramTypes = listOf("int", "java.lang.String"), returnType = "com.x.B"))
        assertFalse(matches(base, name = "a", paramCount = 2,
                paramTypes = listOf("java.lang.String", "int"), returnType = "void"))
    }

    @Test fun `返回类型描述符在快速过滤中与引擎同义`() {
        assertTrue(matches(rule(shape = MethodShape(returnType = MatchPattern("V")))))
        assertTrue(matches(rule(shape = MethodShape(returnType = MatchPattern("[Ljava/lang/String;"))),
                returnType = "java.lang.String[]"))
        assertFalse(matches(rule(shape = MethodShape(returnType = MatchPattern("I"))), returnType = "long"))
    }

    @Test
    fun `形状里的匹配方式与访问标志`() {
        val contains = AnchorRule(id = "t", strings = listOf("s"),
                methodShape = MethodShape(name = MatchPattern("Bind", MatchMode.CONTAINS, ignoreCase = true)))
        assertTrue(matches(contains, name = "onBindViewHolder"))
        assertFalse(matches(contains, name = "onCreate"))

        val regex = AnchorRule(id = "t", strings = listOf("s"),
                methodShape = MethodShape(name = MatchPattern("^on[A-Z]", MatchMode.REGEX)))
        assertTrue(matches(regex, name = "onCreate"))
        assertFalse(matches(regex, name = "create"))

        val exactDescriptor = AnchorRule(id = "t", strings = listOf("s"),
                methodShape = MethodShape(descriptor = "Lx/a;->a()V"))
        assertTrue(matches(exactDescriptor, descriptor = "Lx/a;->a()V"))
        assertFalse(matches(exactDescriptor, descriptor = "Lx/a;->a(I)V"))

        val containsFlag = AnchorRule(id = "t", strings = listOf("s"),
                methodShape = MethodShape(accessFlags = AccessFlag(0x0001, contains = true)))
        assertTrue(matches(containsFlag, accessFlags = 0x0001 or 0x0008))
        assertFalse(matches(containsFlag, accessFlags = 0x0008))

        val exactFlag = AnchorRule(id = "t", strings = listOf("s"),
                methodShape = MethodShape(accessFlags = AccessFlag(0x0008)))
        assertTrue(matches(exactFlag, accessFlags = 0x0008))
        assertFalse(matches(exactFlag, accessFlags = 0x0001 or 0x0008))
    }

    @Test
    fun `备选参数形态在候选集内判定`() {
        val rule = AnchorRule(id = "t", strings = listOf("s"), returnType = "void",
                anyOf = listOf(AnchorRule(id = "a", paramCount = 2),
                        AnchorRule(id = "b", paramCount = 3)))
        assertTrue(MethodFacts.filterable(rule))
        assertTrue(matches(rule, paramCount = 2))
        assertTrue(matches(rule, paramCount = 3))
        assertFalse(matches(rule, paramCount = 4))
        assertFalse(matches(rule, paramCount = 2, returnType = "boolean"))
    }

    @Test
    fun `排除组命中即丢弃`() {
        val rule = AnchorRule(id = "t", strings = listOf("s"),
                noneOf = listOf(AnchorRule(id = "n", methodName = "Y")))
        assertTrue(MethodFacts.filterable(rule))
        assertFalse(matches(rule, name = "Y"))
        assertTrue(matches(rule, name = "X"))
    }
}
