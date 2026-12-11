package com.fullselfbrowsing.phone.shell

import com.fullselfbrowsing.phone.bridge.PairingPayload

object ConsentCopy {
    const val agentLabel = "Nearby terminal"

    fun labelFor(purpose: String, displayName: String): String {
        return if (purpose == "fsb-device-relay" && displayName.isNotBlank()) displayName else agentLabel
    }

    const val whatWillRun = "An accessibility service a coding agent drives."

    const val task = "A nearby coding agent over stdio."

    /** The Wi-Fi wording names the address so the person can check it against the terminal. */
    fun taskFor(label: String, purpose: String = "", dial: String = ""): String {
        if (purpose == PairingPayload.LAN) {
            PairingPayload.lanHost(dial)?.let { return "A nearby coding agent over Wi-Fi at $it." }
        }
        return if (label == agentLabel) task else "A remote coding agent over the relay."
    }

    const val pairFailed = "Could not reach the computer on this Wi-Fi. Scan a fresh code."

    const val reconnecting = "The phone is reconnecting to the paired terminal."

    /** A Wi-Fi binding that keeps failing has usually lost its address. A fresh code carries the new one. */
    fun reconnectingText(unreachable: Boolean): String = if (unreachable) pairFailed else reconnecting

    /** The line under the pairing facts. A failed Wi-Fi attempt replaces "Pairing request sent." */
    fun pairingStatus(status: String, failed: Boolean): String = if (failed) pairFailed else status

    const val allowedPackages =
        "Apps the person opens, except the no-go list this release refuses."

    const val duration = "The binding lasts 60 days or until revoke."

    const val restrictedSettings =
        "Open App info and tap Allow restricted settings. That tap is still required."
}
