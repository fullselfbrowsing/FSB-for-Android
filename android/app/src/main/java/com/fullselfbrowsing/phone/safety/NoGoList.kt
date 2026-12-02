package com.fullselfbrowsing.phone.safety

object NoGoList {
    private val exact = setOf(
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.google.android.apps.walletnfcrel",
        "com.paypal.android.p2pmobile",
        "com.google.android.apps.authenticator2",
        "com.google.android.apps.messaging",
        "com.google.android.gm",
        "com.onepassword.android",
        "com.lastpass.lpandroid",
        "com.google.android.apps.fitness",
        "com.google.android.youtube.kids",
        "com.google.android.apps.kids.familylink",
    )

    fun refuses(packageName: String): Boolean {
        if (packageName in exact) return true
        val lower = packageName.lowercase()
        if (lower.endsWith("permissioncontroller") || lower.endsWith("packageinstaller")) return true
        if (lower.contains("bank") || lower.contains("wallet") || lower.contains("payment")) return true
        return false
    }
}
