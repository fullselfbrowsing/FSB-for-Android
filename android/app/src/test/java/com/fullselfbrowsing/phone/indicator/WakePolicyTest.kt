package com.fullselfbrowsing.phone.indicator

import org.junit.Assert.assertEquals
import org.junit.Test

class WakePolicyTest {
    @Test
    fun highPriorityWithFirebaseMayWake() {
        assertEquals("wake", WakePolicy.decide("high", firebaseConfigured = true))
    }

    @Test
    fun normalPriorityShowsAVisibleNotification() {
        assertEquals("visible notification", WakePolicy.decide("normal", firebaseConfigured = true))
    }

    @Test
    fun missingFirebaseShowsAVisibleNotification() {
        assertEquals("visible notification", WakePolicy.decide("high", firebaseConfigured = false))
    }
}
