package com.irvingguerra.litedash.feature.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDiscoveryTest {
    @Test
    fun detectsCarCameraAndFlyAudioUtilities() {
        assertTrue(isCarUtilityApp("com.flyaudio.avm", "com.flyaudio.avm.MainActivity"))
        assertTrue(isCarUtilityApp("com.blaupunkt.camera360"))
        assertTrue(isCarUtilityApp("com.syu.dvr"))
        assertTrue(isCarUtilityApp("com.vendor.app", "com.vendor.app.ReverseCameraActivity"))
        assertTrue(isCarUtilityApp("cn.flyaudio.android.carsettings"))
        assertTrue(isCarUtilityApp("com.car.dsp.equalizer"))
    }

    @Test
    fun ignoresQihooAntivirusAndOrdinaryApps() {
        assertFalse(isCarUtilityApp("com.qihoo360.mobilesafe"))
        assertFalse(isCarUtilityApp("com.spotify.music"))
        assertFalse(isCarUtilityApp("com.google.android.apps.maps"))
    }

    @Test
    fun mergesWithoutDuplicatingLauncherKeys() {
        val launcher = listOf(App("Maps", "com.maps", "com.maps.Main", hasLauncherCategory = true))
        val extra = listOf(
            App("Maps Duplicate", "com.maps", "com.maps.Main", hasLauncherCategory = false),
            App("360 Camera", "com.flyaudio.avm", "com.flyaudio.avm.Main", hasLauncherCategory = false),
        )
        val merged = mergeAppLists(launcher, extra)
        assertEquals(2, merged.size)
        assertTrue(merged[0].hasLauncherCategory)
        assertFalse(merged[1].hasLauncherCategory)
        assertEquals("com.flyaudio.avm", merged[1].pkg)
    }
}
