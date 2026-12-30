package com.ailecemberi.app.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {
    @Test
    fun detectsNewerVersionByVersionCodeOrSemver() {
        assertTrue(AppUpdateManager.isReleaseNewer(10, "4.3.0", 9, "4.2.0"))
        assertFalse(AppUpdateManager.isReleaseNewer(9, "4.2.0", 9, "4.2.0"))
        assertFalse(AppUpdateManager.isReleaseNewer(8, "4.1.0", 9, "4.2.0"))

        // GitHub API fallback (versionCode == 0) compares semver strings
        assertTrue(AppUpdateManager.isReleaseNewer(0, "v4.3.0", 9, "4.2.0"))
        assertTrue(AppUpdateManager.isReleaseNewer(0, "5.0.0", 9, "4.2.0"))
        assertFalse(AppUpdateManager.isReleaseNewer(0, "v4.2.0", 9, "4.2.0"))
        assertFalse(AppUpdateManager.isReleaseNewer(0, "4.1.9", 9, "4.2.0"))
    }
}
