package com.x.feature.qq

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class QqBackgroundBoundaryTest {
    @Test fun `防撤回不再把后台切换当作撤回指令吞掉`() {
        val feature = QqAntiRecallFeature()
        val removed = QqAntiRecallFeature::class.java.declaredMethods.any {
            it.name == "installSwitchHook"
        }
        assertFalse(removed)
        val rules = File("src/main/assets/anchors/qq.json").readText()
        assertFalse(rules.contains("qq.switch_background"))
        assertFalse(rules.contains("switchToBackGround"))
        assertNotNull(feature)
    }
}
