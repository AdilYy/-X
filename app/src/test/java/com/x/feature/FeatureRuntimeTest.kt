package com.x.feature

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

/** 功能实例登记与派发单测。 */
class FeatureRuntimeTest {

    private class Recorder(id: String) : Feature {

        override val spec = FeatureSpec(id, "标签", "说明", false)

        var toggled: Pair<String, Boolean>? = null
        var appearance = 0
        var failure: Throwable? = null

        override fun install(context: FeatureContext) = Unit

        override fun onConfigChanged(featureId: String, enabled: Boolean) {
            failure?.let { throw it }
            toggled = featureId to enabled
        }

        override fun onAppearanceChanged(featureId: String) {
            appearance++
        }
    }

    @Before
    fun setUp() {
        FeatureRuntime.clear()
    }

    @After
    fun tearDown() {
        FeatureRuntime.clear()
    }

    @Test
    fun `登记后能按编号取到实例`() {
        val feature = Recorder("message_time")
        FeatureRuntime.register(feature)
        assertSame(feature, FeatureRuntime.find("message_time"))
        assertNull(FeatureRuntime.find("unknown"))
    }

    @Test
    fun `开关切换派发到实例`() {
        val feature = Recorder("message_time")
        FeatureRuntime.register(feature)
        FeatureRuntime.onFeatureToggled("message_time", false)
        assertEquals("message_time" to false, feature.toggled)
    }

    @Test
    fun `外观改动派发到实例`() {
        val feature = Recorder("message_time")
        FeatureRuntime.register(feature)
        FeatureRuntime.onAppearanceChanged("message_time")
        assertEquals(1, feature.appearance)
    }

    @Test
    fun `回调抛异常不影响派发方`() {
        val feature = Recorder("message_time")
        feature.failure = IllegalStateException("boom")
        FeatureRuntime.register(feature)
        FeatureRuntime.onFeatureToggled("message_time", true)
    }

    @Test
    fun `清空后不再派发`() {
        val feature = Recorder("message_time")
        FeatureRuntime.register(feature)
        FeatureRuntime.clear()
        FeatureRuntime.onFeatureToggled("message_time", true)
        assertNull(feature.toggled)
    }
}
