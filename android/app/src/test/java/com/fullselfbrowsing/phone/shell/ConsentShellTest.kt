package com.fullselfbrowsing.phone.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun productAccentIsNotTheOverlayAccent() {
        assertEquals("ff6b35", FsbTokens.productAccent)
        assertEquals("ff8c00", FsbTokens.overlayAccent)
        assertNotEquals(FsbTokens.productAccent, FsbTokens.overlayAccent)
        assertFalse(FsbTokens.dynamicColor)
    }
}
