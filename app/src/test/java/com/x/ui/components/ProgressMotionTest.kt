package com.x.ui.components

import org.junit.Assert.*
import org.junit.Test

class ProgressMotionTest {
    @Test fun `显示值平滑追平目标`() {
        val motion = ProgressMotion()
        repeat(600) { motion.advance(0.5f, 16) }
        assertTrue(motion.advance(0.5f, 16) > 0.45f)
    }

    @Test fun `等待期间只允许略超目标`() {
        val motion = ProgressMotion()
        repeat(6_000) { motion.advance(0.86f, 16) }
        val value = motion.advance(0.86f, 16)
        assertTrue(value <= 0.89f + 1e-3f)
        assertTrue(value > 0.84f)
    }

    @Test fun `目标回退时显示值不回退`() {
        val motion = ProgressMotion()
        repeat(600) { motion.advance(0.9f, 16) }
        val high = motion.advance(0.9f, 16)
        repeat(600) { motion.advance(0.2f, 16) }
        assertTrue(motion.advance(0.2f, 16) >= high)
    }
}
