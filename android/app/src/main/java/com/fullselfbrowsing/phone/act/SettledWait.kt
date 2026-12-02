package com.fullselfbrowsing.phone.act

open class SettleClock {
    open fun sleep(ms: Long) = Unit
    open fun now(): Long = 0L
}

class InstantSettle : SettleClock() {
    private var at = 0L

    override fun sleep(ms: Long) {
        at += ms
    }

    override fun now(): Long = at
}

class RealSettle : SettleClock() {
    override fun sleep(ms: Long) {
        if (ms > 0) Thread.sleep(ms)
    }

    override fun now(): Long = System.currentTimeMillis()
}

class SettledWait(
    private val sample: () -> String,
    private val clock: SettleClock = RealSettle(),
) {
    fun await(before: String): String {
        val start = clock.now()
        var last = sample()
        var quietSince = start
        while (clock.now() - start < MAX_MS) {
            val remaining = MAX_MS - (clock.now() - start)
            if (remaining <= 0) break
            clock.sleep(minOf(QUIET_MS, remaining))
            val next = sample()
            if (next != last) {
                last = next
                quietSince = clock.now()
            } else if (clock.now() - quietSince >= QUIET_MS) {
                break
            }
        }
        return if (last.isEmpty()) before else last
    }

    companion object {
        const val MAX_MS = 500L
        const val QUIET_MS = 100L
    }
}
