package com.example

import com.example.services.AppUpdaterService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterVersionComparatorTest {

    @Test
    fun normalizeVersionName_trimsAndStripsLeadingV() {
        assertEquals("1.10", AppUpdaterService.normalizeVersionName("v1.10"))
        assertEquals("1.10", AppUpdaterService.normalizeVersionName("  V1.10  "))
        assertEquals("1.10.1", AppUpdaterService.normalizeVersionName("1.10.1"))
    }

    @Test
    fun parseVersionSegments_splitsNumericSegments() {
        assertEquals(listOf(1, 10), AppUpdaterService.parseVersionSegments("1.10"))
        assertEquals(listOf(1, 9), AppUpdaterService.parseVersionSegments("v1.9"))
        assertEquals(listOf(1, 10, 1), AppUpdaterService.parseVersionSegments("V1.10.1"))
    }

    @Test
    fun compareVersionSegments_handlesDoubleDigitAndTrailingZerosCorrectly() {
        assertTrue(AppUpdaterService.compareVersionSegments("1.10", "1.9") > 0)
        assertTrue(AppUpdaterService.compareVersionSegments("1.9", "1.10") < 0)
        assertEquals(0, AppUpdaterService.compareVersionSegments("v1.10", "1.10"))
        assertEquals(0, AppUpdaterService.compareVersionSegments("1.10.0", "1.10"))
        assertTrue(AppUpdaterService.compareVersionSegments("1.10.1", "1.10") > 0)
        assertTrue(AppUpdaterService.compareVersionSegments("1.0.9", "1.10") < 0)
    }

    @Test
    fun isStrictUpdateAvailable_neverPromptsWhenSameOrOlderVersionInstalled() {
        // Already on 1.10 matching remote v1.10 (even if remoteVersionCode is 110 vs installed 10)
        assertFalse(
            AppUpdaterService.isStrictUpdateAvailable(
                currentVersionName = "1.10",
                currentVersionCode = 10L,
                remoteVersionName = "v1.10",
                remoteVersionCode = 110L,
                hasExplicitRemoteVersionCode = true
            )
        )
        // Already on 1.10 while remote is older 1.9
        assertFalse(
            AppUpdaterService.isStrictUpdateAvailable(
                currentVersionName = "1.10",
                currentVersionCode = 10L,
                remoteVersionName = "1.9",
                remoteVersionCode = 109L,
                hasExplicitRemoteVersionCode = true
            )
        )
        // Already on 1.10 while remote is 1.10.0 with no explicit versionCode
        assertFalse(
            AppUpdaterService.isStrictUpdateAvailable(
                currentVersionName = "1.10",
                currentVersionCode = 10L,
                remoteVersionName = "1.10.0",
                remoteVersionCode = 0L,
                hasExplicitRemoteVersionCode = false
            )
        )
    }

    @Test
    fun isStrictUpdateAvailable_promptsOnlyWhenStrictlyNewer() {
        // Strictly newer semver without explicit remoteVersionCode (remoteVersionCode <= 0 ignored)
        assertTrue(
            AppUpdaterService.isStrictUpdateAvailable(
                currentVersionName = "1.10",
                currentVersionCode = 10L,
                remoteVersionName = "v1.10.1",
                remoteVersionCode = 0L,
                hasExplicitRemoteVersionCode = false
            )
        )
        // Strictly newer semver AND higher explicit versionCode
        assertTrue(
            AppUpdaterService.isStrictUpdateAvailable(
                currentVersionName = "1.10",
                currentVersionCode = 10L,
                remoteVersionName = "1.11",
                remoteVersionCode = 11L,
                hasExplicitRemoteVersionCode = true
            )
        )
        // Newer semver but explicit versionCode is NOT higher -> false
        assertFalse(
            AppUpdaterService.isStrictUpdateAvailable(
                currentVersionName = "1.10",
                currentVersionCode = 110L,
                remoteVersionName = "1.11",
                remoteVersionCode = 11L,
                hasExplicitRemoteVersionCode = true
            )
        )
    }
}
