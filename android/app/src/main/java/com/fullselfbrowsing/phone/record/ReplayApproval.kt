package com.fullselfbrowsing.phone.record

import com.fullselfbrowsing.phone.safety.ConfirmationGate

internal class ReplayApproval(
    private val gate: ConfirmationGate,
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Volatile private var current: ReplayRequest? = null
    val busy get() = current != null

    @Synchronized
    fun stage(session: SignedSession, requestId: String, pkg: String, generation: Long): ReplayRequest? {
        if (current != null || gate.refresh() || session.steps.isEmpty()) return null
        val request = ReplayRequest(session, requestId, pkg, generation, now() + REQUEST_MS)
        current = request
        return request
    }

    @Synchronized
    fun resolve(approved: Boolean): ReplayResolution? {
        val request = current ?: return null
        if (request.started) return null
        val valid = approved && now() < request.deadline &&
            gate.consumeApproval(TOOL, request.foregroundPackage, request.session.hash)
        if (valid) request.started = true else current = null
        return ReplayResolution(request, valid)
    }

    @Synchronized
    fun isPending(request: ReplayRequest): Boolean = current === request && !request.started

    @Synchronized
    fun canContinue(request: ReplayRequest, generation: Long): Boolean =
        current === request && request.started && generation == request.generation && now() < request.deadline

    @Synchronized
    fun finish(request: ReplayRequest) {
        if (current === request) current = null
    }

    @Synchronized
    fun cancel() {
        current = null
    }

    companion object {
        const val TOOL = "replay_session"
        const val REQUEST_MS = 40_000L
    }
}

internal data class ReplayRequest(
    val session: SignedSession,
    val requestId: String,
    val foregroundPackage: String,
    val generation: Long,
    val deadline: Long,
    var started: Boolean = false,
)

internal data class ReplayResolution(val request: ReplayRequest, val approved: Boolean)
