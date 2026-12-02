package com.fullselfbrowsing.phone.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ConsentShellTest {
    @Test
    fun consentCopyNamesTheFourFacts() {
        assertTrue(ConsentCopy.whatWillRun.isNotBlank())
        assertTrue(ConsentCopy.task.isNotBlank())
        assertTrue(ConsentCopy.allowedPackages.isNotBlank())
        assertTrue(ConsentCopy.duration.isNotBlank())
        val task = ConsentCopy.task.lowercase()
        assertTrue(task.contains("nearby"))
        assertTrue(task.contains("coding agent"))
        assertTrue(task.contains("stdio"))
    }

    @Test
    fun relayConsentNamesTheClientAndNearbyStaysNearby() {
        assertEquals("Nearby terminal", ConsentCopy.labelFor("fsb-device-pair", "agent.example"))
        assertEquals("agent.example", ConsentCopy.labelFor("fsb-device-relay", "agent.example"))
    }

    @Test
    fun productAccentIsNotTheOverlayAccent() {
        assertEquals("ff6b35", FsbTokens.productAccent)
        assertEquals("ff8c00", FsbTokens.overlayAccent)
        assertNotEquals(FsbTokens.productAccent, FsbTokens.overlayAccent)
        assertFalse(FsbTokens.dynamicColor)
    }

    @Test
    fun restrictedSettingsNamesTheAppInfoTap() {
        val copy = ConsentCopy.restrictedSettings.lowercase()
        assertTrue(copy.contains("app info"))
        assertTrue(copy.contains("allow restricted settings"))
        assertFalse(copy.contains("adb skips"))
        assertFalse(copy.contains("skips restricted"))
    }

    @Test
    fun serviceXmlHasTheRequiredFlags() {
        val xml = repoFile("android/app/src/main/res/xml/accessibility_service_config.xml").readText()
        assertTrue(xml.contains("canRetrieveWindowContent"))
        assertTrue(xml.contains("canPerformGestures"))
        assertTrue(xml.contains("canTakeScreenshot"))
        assertTrue(xml.contains("flagRetrieveInteractiveWindows"))
        assertTrue(xml.contains("flagReportViewIds"))
        assertFalse(xml.contains("is" + "Accessibility" + "Tool"))
        assertFalse(xml.contains("flagInputMethodEditor"))
        assertFalse(xml.contains("flagRequest" + "FilterKeyEvents"))
    }

    @Test
    fun manifestQueriesLauncherAndKeepsCleartextLocal() {
        val manifest = repoFile("android/app/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("com.fullselfbrowsing.phone"))
        assertTrue(manifest.contains("android.intent.action.MAIN"))
        assertTrue(manifest.contains("android.intent.category.LAUNCHER"))
        assertTrue(manifest.contains("connectedDevice"))
        assertTrue(manifest.contains("accessibility_service_config"))
        assertFalse(manifest.contains("usesCleartextTraffic"))
        assertFalse(manifest.contains("is" + "Accessibility" + "Tool"))
        assertFalse(manifest.contains("QUERY_" + "ALL_" + "PACKAGES"))
    }

    private fun repoFile(relative: String): File {
        val root = System.getProperty("fsb.repo.root")
            ?: error("fsb.repo.root is not set")
        return File(root, relative)
    }
}
