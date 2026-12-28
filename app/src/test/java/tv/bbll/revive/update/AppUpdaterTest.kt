package tv.bbll.revive.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun isRemoteVersionNewer_comparesSemanticSegments() {
        assertTrue(AppUpdater.isRemoteVersionNewer("rv2.1.0", "rv2.0.0"))
        assertTrue(AppUpdater.isRemoteVersionNewer("rv2.0.1", "rv2.0.0"))
        assertFalse(AppUpdater.isRemoteVersionNewer("rv2.0.0", "rv2.0.0"))
        assertFalse(AppUpdater.isRemoteVersionNewer("rv1.7.0", "rv2.0.0"))
    }

    @Test
    fun shouldPromptUpdate_respectsIgnoredTagOnSilentCheckOnly() {
        assertFalse(AppUpdater.shouldPromptUpdate("rv3.0.2", "rv3.0.1", silent = true, ignoredTag = "rv3.0.2"))
        assertFalse(AppUpdater.shouldPromptUpdate("rv3.0.2", "rv3.0.1", silent = true, ignoredTag = " RV3.0.2 "))
        assertTrue(AppUpdater.shouldPromptUpdate("rv3.1.0", "rv3.0.1", silent = true, ignoredTag = "rv3.0.2"))
        assertTrue(AppUpdater.shouldPromptUpdate("rv3.0.2", "rv3.0.1", silent = false, ignoredTag = "rv3.0.2"))
        assertFalse(AppUpdater.shouldPromptUpdate("rv3.0.1", "rv3.0.1", silent = false, ignoredTag = ""))
    }
}
