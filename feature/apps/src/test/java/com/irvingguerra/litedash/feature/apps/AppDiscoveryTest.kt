package com.irvingguerra.litedash.feature.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDiscoveryTest {
    @Test
    fun detectsCarCameraAndUtilityApps() {
        assertTrue(isCarUtilityApp("com.flyaudio.avm", "com.flyaudio.avm.MainActivity"))
        assertTrue(isCarUtilityApp("com.blaupunkt.camera360"))
        assertTrue(isCarUtilityApp("com.syu.dvr"))
        assertTrue(isCarUtilityApp("com.vendor.app", "com.vendor.app.ReverseCameraActivity"))
        assertTrue(isCarUtilityApp("cn.flyaudio.android.carsettings"))
        assertTrue(isCarUtilityApp("com.car.dsp.equalizer"))
    }

    @Test
    fun ignoresLauncherDummyShortcutsAndOrdinaryApps() {
        assertFalse(isCarUtilityApp("com.qihoo360.mobilesafe"))
        assertFalse(isCarUtilityApp("com.spotify.music"))
        assertFalse(isCarUtilityApp("com.google.android.apps.maps"))
        // Brand name alone must not match random activities (e.g., dummy Netflix/YouTube launcher shortcuts).
        assertFalse(isCarUtilityApp("com.flyaudio.launcher", "com.flyaudio.launcher.NetflixActivity"))
        assertFalse(isCarUtilityApp("com.blaupunkt.launcher", "com.blaupunkt.launcher.YouTubeActivity"))
        // HOME launcher packages are excluded unless the activity itself is a camera/360°/AVM/DVR utility.
        assertFalse(
            shouldIncludeExtraApp(
                pkg = "com.flyaudio.launcher",
                activity = "com.flyaudio.launcher.NetflixActivity",
                inLauncherPkgs = false,
                isHomePkg = true,
                isPreferred = true,
                includeAll = true,
            ),
        )
        assertTrue(
            shouldIncludeExtraApp(
                pkg = "com.flyaudio.launcher",
                activity = "com.flyaudio.launcher.Avm360Activity",
                inLauncherPkgs = false,
                isHomePkg = true,
                isPreferred = false,
                includeAll = false,
            ),
        )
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
