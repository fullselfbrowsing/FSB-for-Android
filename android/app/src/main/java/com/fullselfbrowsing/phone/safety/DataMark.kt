package com.fullselfbrowsing.phone.safety

object DataMark {
    const val PREFIX = "<<untrusted-content>>"
    const val SUFFIX = "<</untrusted-content>>"

    fun wrap(text: String): String = PREFIX + text + SUFFIX
}
