package com.fullselfbrowsing.phone.safety

class TypedSecrets {
    private val values = LinkedHashSet<String>()

    fun remember(text: String) {
        if (text.length >= 4) values.add(text)
    }

    fun contains(text: String): Boolean = text in values

    fun snapshot(): Set<String> = values.toSet()
}
