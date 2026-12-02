package com.fullselfbrowsing.phone.indicator

object WakePolicy {
    fun decide(priority: String, firebaseConfigured: Boolean): String {
        return if (priority == "high" && firebaseConfigured) "wake" else "visible notification"
    }
}
