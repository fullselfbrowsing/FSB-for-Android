package com.fullselfbrowsing.phone.shell

object ConsentCopy {
    const val agentLabel = "Nearby terminal"

    fun labelFor(purpose: String, displayName: String): String {
        return if (purpose == "fsb-device-relay" && displayName.isNotBlank()) displayName else agentLabel
    }

    const val whatWillRun = "An accessibility service a coding agent drives."

    const val task = "A nearby coding agent over stdio."

    fun taskFor(label: String): String {
        return if (label == agentLabel) task else "A remote coding agent over the relay."
    }

    const val allowedPackages =
        "Apps the person opens, except the no-go list this release refuses."

    const val duration = "The binding lasts 60 days or until revoke."

    const val restrictedSettings =
        "Open App info and tap Allow restricted settings. That tap is still required."
}
