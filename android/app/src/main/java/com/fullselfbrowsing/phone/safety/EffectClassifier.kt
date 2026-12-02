package com.fullselfbrowsing.phone.safety

enum class Effect {
    Send,
    Purchase,
    Delete,
    AccountChange,
    Install,
    PermissionGrant,
    Ordinary,
    Unsure,
}

object EffectClassifier {
    fun classify(label: String?, tool: String): Effect {
        val text = (label ?: "").lowercase()
        if (text.contains("unsure") || tool == "unsure") return Effect.Unsure
        if (text.contains("send")) return Effect.Send
        if (text.contains("pay") || text.contains("purchase") || text.contains("buy")) return Effect.Purchase
        if (text.contains("delete") || text.contains("remove account")) return Effect.Delete
        if (text.contains("password") || text.contains("account")) return Effect.AccountChange
        if (tool == "install" || text.contains("install")) return Effect.Install
        if (text.contains("permission")) return Effect.PermissionGrant
        return Effect.Ordinary
    }
}
