package com.x.host

import com.x.feature.FeatureProcess
import com.x.feature.FeatureRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostProfileProcessTest {
    @Test
    fun `微信小程序进程被接纳并分类为WEB`() {
        val profile = HostRegistry.find("com.tencent.mm")!!
        val process = "com.tencent.mm:appbrand0"
        assertTrue(profile.acceptsProcess("com.tencent.mm", process))
        assertEquals(setOf(FeatureProcess.WEB), profile.processKinds(process))
        assertTrue(FeatureProcess.WEB in FeatureRegistry.find("mini_program_video_ads")!!.processes)
    }
}
