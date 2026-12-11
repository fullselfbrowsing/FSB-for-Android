package com.fullselfbrowsing.phone.safety

class TypedSecrets {
    private val values = LinkedHashSet<String>()
    private val vaultValues = LinkedHashSet<String>()
    private val vaultNumbers = LinkedHashMap<String, Regex>()

    @Synchronized
    fun remember(text: String) {
        if (text.length >= 4) values.add(text)
    }

    @Synchronized
    fun contains(text: String): Boolean = text in values

    @Synchronized
    fun snapshot(): Set<String> = values.toSet()

    @Synchronized
    internal fun rememberVaultValue(text: String, digits: Boolean = false) {
        if (text.isEmpty()) return
        vaultValues.add(text)
        if (digits && text.all { it in '0'..'9' }) {
            vaultNumbers[text] = Regex(text.toList().joinToString("[\\s\\p{Pd}]*"))
        }
    }

    @Synchronized
    fun redactVault(text: String): String {
        var redacted = text
        for (value in vaultValues) redacted = redacted.replace(value, "••••")
        for (pattern in vaultNumbers.values) redacted = pattern.replace(redacted, "••••")
        return redacted
    }
}
