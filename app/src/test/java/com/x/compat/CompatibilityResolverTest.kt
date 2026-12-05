package com.x.compat

import com.x.adapt.Resolution
import com.x.adapt.ResolutionSource
import com.x.adapt.TargetRegistry
import com.x.adapt.TargetReport
import com.x.host.HostRegistry
import com.x.host.HostVersion
import com.x.rule.AnchorRule
import com.x.rule.RuleSet
import com.x.rule.selectForVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 适配入口解析单测。 */
class CompatibilityResolverTest {

    private fun version(code: Long, name: String = "8.0.80") = HostVersion(code, name, "")

    private val wechat = HostRegistry.find("com.tencent.mm")

    @Test
    fun `登记的宿主返回适配入口`() {
        val adapter = CompatibilityResolver.resolve(wechat, version(3220))
        assertEquals("wechat", adapter?.hostId)
    }

    @Test
    fun `QQ 已登记`() {
        assertEquals("qq", CompatibilityResolver.resolve(
                HostRegistry.find("com.tencent.mobileqq"), version(1, "9.1.0")
        )?.hostId)
    }

    @Test
    fun `未登记的包名不返回适配入口`() {
        assertNull(CompatibilityResolver.resolve(HostRegistry.find("com.example.app"), version(3220)))
    }

    @Test
    fun `版本不可读时不返回适配入口`() {
        assertNull(CompatibilityResolver.resolve(wechat, version(0, "?")))
        assertNull(CompatibilityResolver.resolve(wechat, null))
    }

    @Test
    fun `版本号变化不改变接口命中结论`() {
        val report = TargetReport().apply {
            resolved("anchor", ResolutionSource.AUTO, "descriptor", emptyList(), "")
        }
        val set = RuleSet(1, "wechat", 1, "asset", listOf(AnchorRule("anchor", methodName = "a")))
        for (code in listOf(3220L, 3300L, 9999L)) {
            assertEquals(
                CompatibilityStatus.AUTO,
                CompatibilityResolver.runtimeStatus(version(code), set, report)
            )
        }
    }

    private val rules = RuleSet(1, "wechat", 1, "asset", listOf(AnchorRule("anchor", methodName = "a")))
    private val adapter get() = checkNotNull(CompatibilityResolver.resolve(wechat, version(3220)))

    private fun successful(report: TargetReport): Resolution =
            Resolution.success(adapter, TargetRegistry.Result(emptyMap(), report))

    @Test
    fun `接口完整命中即被视为生效`() {
        val clean = successful(TargetReport().apply {
            resolved("anchor", ResolutionSource.AUTO, "descriptor", emptyList(), "")
        })
        for (code in listOf(3220L, 3300L)) {
            assertEquals(CompatibilityStatus.AUTO, CompatibilityResolver.statusFor(rules.selectForVersion(code), clean))
        }
        assertEquals(CompatibilityStatus.UNVERIFIED, CompatibilityResolver.statusFor(rules.selectForVersion(3220), null))
        assertEquals(CompatibilityStatus.UNVERIFIED, CompatibilityResolver.statusFor(rules.selectForVersion(null), clean))
    }

    @Test
    fun `冲突缺失和空报告不能标为生效`() {
        val registered = rules
        val selection = registered.selectForVersion(3220)
        val report = TargetReport().apply {
            resolved("anchor", ResolutionSource.AUTO, "descriptor", emptyList(), "")
        }
        val conflict = AnchorRule("conflict", methodName = "b")
        val withConflicts = registered.copy(rules = registered.rules + listOf(conflict, conflict)).selectForVersion(3220)
        assertEquals(CompatibilityStatus.PARTIAL, CompatibilityResolver.statusFor(withConflicts, successful(report)))
        report.optionalMissing("optional", "", "")
        assertEquals(CompatibilityStatus.AUTO, CompatibilityResolver.statusFor(selection, successful(report)))
        assertEquals(CompatibilityStatus.UNSUPPORTED, CompatibilityResolver.statusFor(selection, successful(TargetReport())))
        assertEquals(CompatibilityStatus.UNSUPPORTED, CompatibilityResolver.statusFor(selection, Resolution.failure(adapter, listOf("失败"))))
    }

    @Test
    fun runtimeStatusRequiresCompleteResultsOnBothHosts() {
        val clean = TargetReport().apply {
            resolved("anchor", ResolutionSource.AUTO, "descriptor", emptyList(), "")
        }
        for ((host, code, name) in listOf(Triple("wechat", 3220L, "8.0.80"), Triple("qq", 16750L, "9.3.80"))) {
            val set = rules.copy(hostId = host)
            val current = version(code, name)
            assertEquals(CompatibilityStatus.AUTO, CompatibilityResolver.runtimeStatus(current, set, clean))
            assertEquals(CompatibilityStatus.AUTO, CompatibilityResolver.runtimeStatus(version(code + 1, name), set, clean))
            val missing = TargetReport().apply {
                merge(clean)
                optionalMissing("optional", "not found", "")
            }
            assertEquals(CompatibilityStatus.AUTO, CompatibilityResolver.runtimeStatus(current, set, missing))
            assertEquals(CompatibilityStatus.PARTIAL, CompatibilityResolver.runtimeStatus(current, set.copy(conflictIds = setOf("conflict")), clean))
            assertEquals(CompatibilityStatus.UNSUPPORTED, CompatibilityResolver.runtimeStatus(current, set, TargetReport()))
        }
    }
}
