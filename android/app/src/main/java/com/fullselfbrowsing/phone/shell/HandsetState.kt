package com.fullselfbrowsing.phone.shell

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

internal object HandsetState {
    val bound = MutableStateFlow(false)
    val reconnecting = MutableStateFlow(false)
    /** The last Wi-Fi pairing attempt ended without a binding. */
    val pairFailed = MutableStateFlow(false)
    /** A Wi-Fi binding has dropped and keeps failing to reconnect. */
    val unreachable = MutableStateFlow(false)
    val paused = MutableStateFlow(false)
    val stopped = MutableStateFlow("")
    val agent = MutableStateFlow(ConsentCopy.agentLabel)

    private fun state(c: Context) = c.getSharedPreferences("handset", Context.MODE_PRIVATE)

    fun restore(c: Context) {
        stopped.value = state(c).getString("stopped", "").orEmpty()
        agent.value = state(c).getString("agent", ConsentCopy.agentLabel) ?: ConsentCopy.agentLabel
    }

    fun paired(c: Context, label: String) {
        state(c).edit().putString("agent", label).remove("stopped").apply()
        agent.value = label
        stopped.value = ""
        pairFailed.value = false
        unreachable.value = false
        bound.value = true
    }

    fun stop(c: Context, reason: String) {
        state(c).edit().putString("stopped", reason).apply()
        stopped.value = reason
        pairFailed.value = false
        unreachable.value = false
        bound.value = false
    }

    fun dismiss(c: Context) {
        state(c).edit().remove("stopped").apply()
        stopped.value = ""
    }
}
