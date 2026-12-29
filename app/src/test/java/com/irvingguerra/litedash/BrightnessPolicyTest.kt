package com.irvingguerra.litedash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrightnessPolicyTest {
    @Test
    fun doesNotRewriteWhenStateIsUnchanged() {
        val day = AppliedBrightness(enabled = true, allApps = true, systemWritable = true, level = 80)
        assertTrue(shouldWriteSystemBrightness(day, previous = null))
        assertFalse(shouldWriteSystemBrightness(day, previous = day))
    }

    @Test
    fun writesOnDayNightTransitionAndSkipsWhenUnavailable() {
        val day = AppliedBrightness(enabled = true, allApps = true, systemWritable = true, level = 80)
        val night = day.copy(level = 25)
        assertTrue(shouldWriteSystemBrightness(night, previous = day))
        assertFalse(shouldWriteSystemBrightness(night.copy(systemWritable = false), previous = day))
        assertFalse(shouldWriteSystemBrightness(night.copy(allApps = false), previous = day))
        assertFalse(shouldWriteSystemBrightness(night.copy(enabled = false), previous = day))
    }

    @Test
    fun convertsPercentToAndFromSystemRange() {
        // 0% clamps to MIN_BRIGHTNESS (1%), and 1 * 255 / 100 = 2.
        assertEquals(2, percentToSystemBrightness(0))
        assertEquals(255, percentToSystemBrightness(100))
        assertEquals(127, percentToSystemBrightness(50))
        assertEquals(1, systemBrightnessToPercent(1))
        assertEquals(100, systemBrightnessToPercent(255))
        assertEquals(50, systemBrightnessToPercent(128))
    }
}
