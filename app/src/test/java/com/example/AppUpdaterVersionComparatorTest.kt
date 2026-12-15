package com.example

import com.example.model.GithubUpdatePushConfig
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
        assertFalse(
            AppUpdaterService.isStrictUpdateAvailable(
                currentVersionName = "1.10",
                currentVersionCode = 10L,
                remoteVersionName = "v1.10",
                remoteVersionCode = 110L,
                hasExplicitRemoteVersionCode = true
            )
        )
        assertFalse(
            AppUpdaterService.isStrictUpdateAvailable(
                currentVersionName = "1.10",
                currentVersionCode = 10L,
                remoteVersionName = "1.9",
                remoteVersionCode = 109L,
                hasExplicitRemoteVersionCode = true
            )
        )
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
        assertTrue(
            AppUpdaterService.isStrictUpdateAvailable(
                currentVersionName = "1.10",
                currentVersionCode = 10L,
                remoteVersionName = "v1.10.1",
                remoteVersionCode = 0L,
                hasExplicitRemoteVersionCode = false
            )
        )
        assertTrue(
            AppUpdaterService.isStrictUpdateAvailable(
                currentVersionName = "1.10",
                currentVersionCode = 10L,
                remoteVersionName = "1.11",
                remoteVersionCode = 11L,
                hasExplicitRemoteVersionCode = true
            )
        )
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

    @Test
    fun shouldShowAdminPush_enforcesActivePushIdDismissalAndInstalledVersion() {
        val basePush = GithubUpdatePushConfig(
            active = true,
            pushId = "push_2026_12_15_01",
            versionName = "1.11",
            versionCode = 11,
            apkUrl = "https://github.com/rkmenoneng-cell/BANGLA-IT-App/releases/download/v1.11/app-release.apk"
        )

        // Active fresh pushId for newer version -> shows popup
        assertTrue(
            AppUpdaterService.shouldShowAdminPush(
                push = basePush,
                installedVersionName = "1.10",
                installedVersionCode = 10L,
                dismissedPushId = ""
            )
        )

        // Inactive push -> NEVER shows popup
        assertFalse(
            AppUpdaterService.shouldShowAdminPush(
                push = basePush.copy(active = false),
                installedVersionName = "1.10",
                installedVersionCode = 10L,
                dismissedPushId = ""
            )
        )

        // Empty pushId -> NEVER shows popup
        assertFalse(
            AppUpdaterService.shouldShowAdminPush(
                push = basePush.copy(pushId = ""),
                installedVersionName = "1.10",
                installedVersionCode = 10L,
                dismissedPushId = ""
            )
        )

        // User tapped "Update Later" (dismissed_push_id == pushId) -> suppressed
        assertFalse(
            AppUpdaterService.shouldShowAdminPush(
                push = basePush,
                installedVersionName = "1.10",
                installedVersionCode = 10L,
                dismissedPushId = "push_2026_12_15_01"
            )
        )

        // Admin clicks "Push Update Message" again with a new pushId -> shows again
        assertTrue(
            AppUpdaterService.shouldShowAdminPush(
                push = basePush.copy(pushId = "push_2026_12_15_02"),
                installedVersionName = "1.10",
                installedVersionCode = 10L,
                dismissedPushId = "push_2026_12_15_01"
            )
        )

        // Already installed (1.11 == 1.11) -> suppressed even on new pushId
        assertFalse(
            AppUpdaterService.shouldShowAdminPush(
                push = basePush.copy(pushId = "push_2026_12_15_03"),
                installedVersionName = "1.11",
                installedVersionCode = 11L,
                dismissedPushId = ""
            )
        )
    }
}
