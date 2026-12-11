package com.fullselfbrowsing.phone.record

import com.fullselfbrowsing.phone.safety.ConfirmationGate
import org.junit.Assert.*
import org.junit.Test

class ReplayApprovalTest {
    @Test fun oneLocalApprovalBindsTheManifestAndConnection() {
        var time = 100L
        val pkg = "com.android.settings"
        val gate = ConfirmationGate { time }
        val approvals = ReplayApproval(gate) { time }
        val session = SignedSession("session", "digest", listOf(ReplayStep(pkg, "back", "Went back")), emptyMap())
        val request = approvals.stage(session, "call", pkg, 1)!!
        gate.open(ReplayApproval.TOOL, pkg, session.hash)
        assertFalse(approvals.canContinue(request, 1))
        assertNull(approvals.stage(session, "second", pkg, 1))
        gate.resolve(true)
        assertEquals(true, approvals.resolve(true)?.approved)
        assertTrue(approvals.canContinue(request, 1))
        assertFalse(approvals.canContinue(request, 2))
        assertNull(approvals.resolve(true))
        time += ReplayApproval.REQUEST_MS
        assertFalse(approvals.canContinue(request, 1))
    }

    @Test fun rejectsWrongOrMissingLocalApproval() {
        val pkg = "com.android.settings"
        val gate = ConfirmationGate { 1L }
        val approvals = ReplayApproval(gate) { 1L }
        val session = SignedSession("session", "digest", listOf(ReplayStep(pkg, "back", "Went back")), emptyMap())
        approvals.stage(session, "call", pkg, 1)
        assertEquals(false, approvals.resolve(true)?.approved)
        approvals.stage(session, "second", pkg, 1)
        gate.open(ReplayApproval.TOOL, pkg, "different-digest")
        gate.resolve(true)
        assertEquals(false, approvals.resolve(true)?.approved)
    }
}
