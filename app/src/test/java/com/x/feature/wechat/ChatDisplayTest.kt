package com.x.feature.wechat

import com.x.config.ConfigDocument
import com.x.config.XSettings
import com.x.feature.AvatarTime
import org.junit.Assert.*
import org.junit.Test

class ChatDisplayTest {
    @Test fun timeUsesActualAvatarEdges() {
        val below = AvatarTime.place(320, 140, 10, 20, 52, 62, 38, 12, false, 2, 0)!!
        assertEquals(64, below.y)
        assertEquals(12, below.x)
        assertEquals(42, below.avatarHeight)
        assertEquals(20, below.avatarTop)
        val above = AvatarTime.place(320, 140, 268, 20, 310, 62, 38, 12, true, 2, 0)!!
        assertEquals(6, above.y)
        assertEquals(270, above.x)
    }

    @Test fun timeStaysInAvatarColumnAndNeverCrossesTheImage() {
        for (above in listOf(true, false)) for (incoming in listOf(true, false)) {
            val left = if (incoming) 8 else 272
            for (height in 40..100) for (start in 0..height - 40) {
                val p = AvatarTime.place(320, height, left, start, left + 40, start + 40,
                        52, 12, above, 0, 500)!!
                val h = kotlin.math.ceil(12 * p.textScale).toInt()
                val w = kotlin.math.ceil(52 * p.textScale).toInt()
                assertTrue(p.x >= 0 && p.x + w <= 320 && p.y >= 0 && p.y + h <= height)
                assertTrue(if (incoming) p.x + w <= left + 40 else p.x >= left)
                assertTrue(p.avatarTop >= 0 && p.avatarTop + p.avatarHeight <= height)
                assertEquals(if (above) p.avatarTop - h else p.avatarTop + p.avatarHeight, p.y)
                assertTrue(p.avatarHeight in 32..40)
            }
        }
    }

    @Test fun clippedAvatarStaysInsideItsWrapper() {
        val below = AvatarTime.place(320, 62, 10, 20, 50, 60, 40, 11, false, 0, 0, 20, 60)!!
        assertTrue(below.avatarTop >= 20 && below.avatarTop + below.avatarHeight <= 60)
        assertEquals(below.avatarTop + below.avatarHeight, below.y)
        val above = AvatarTime.place(320, 150, 10, 2, 50, 42, 40, 11, true, 0, 0, 2, 42)!!
        assertTrue(above.avatarTop >= 2 && above.avatarTop + above.avatarHeight <= 42)
        assertEquals(0, above.y)
    }

    @Test fun badBoundsAndOversizeLabelsAvoidTheBubble() {
        assertNull(AvatarTime.place(300, 60, 10, 0, 10, 40, 50, 12, true, 0, 0))
        assertNull(AvatarTime.place(300, 60, 10, 0, 50, 40, 200, 12, false, 0, 0))
    }

    @Test fun momentsSourceValidation() {
        for (item in SourceLabel.presets) assertEquals(item, SourceLabel.parse(item.encoded))
        assertNull(SourceLabel.parse("bad|name"))
        assertNull(SourceLabel.parse("wx00020f3788b9b216| "))
    }

    @Test fun backupSeparatesHosts() {
        val common = mapOf(XSettings.KEY_TIME_POSITION to "above")
        val values = common + mapOf(XSettings.KEY_MOMENTS_SOURCE_LABEL to SourceLabel.presets.first().encoded,
                WeChatFeatures.MOMENTS_SOURCE.configKey to true)
        assertEquals(values, ConfigDocument.decode(ConfigDocument.encode(values, "wechat"), "wechat"))
        assertEquals(common, ConfigDocument.decode(ConfigDocument.encode(values, "qq"), "qq"))
    }
}
