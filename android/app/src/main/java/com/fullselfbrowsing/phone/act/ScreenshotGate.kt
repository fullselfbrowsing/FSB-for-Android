package com.fullselfbrowsing.phone.act

/**
 * Android refuses a second accessibility screenshot inside a short interval of the first, counted per
 * service. The session recorder and the agent both take screenshots, so they share this record of the
 * last request: the recorder gives way and the agent waits. Recording must never cost the agent a capture.
 */
internal class ScreenshotGate(
    intervalMs: Long,
    private val now: () -> Long,
    private val sleep: (Long) -> Unit,
) {
    @Volatile var intervalMs = intervalMs
        private set
    private var last: Long? = null

    /** The recorder's entry: takes the slot only when the interval has passed. */
    @Synchronized
    fun tryAcquire(): Boolean {
        val time = now()
        val previous = last
        if (previous != null && time - previous < intervalMs) return false
        last = time
        return true
    }

    /** The agent's entry: reserves the next free slot and waits for it. */
    fun acquire() {
        val wait = synchronized(this) {
            val time = now()
            val slot = last?.let { maxOf(time, it + intervalMs) } ?: time
            last = slot
            slot - time
        }
        if (wait > 0) sleep(wait)
    }

    /** For a request that is sent later than its slot was taken. */
    @Synchronized
    fun stamp() {
        val time = now()
        if (last?.let { time > it } != false) last = time
    }

    /** The system refused a request this gate allowed, so its interval is longer than assumed. */
    @Synchronized
    fun widen() {
        intervalMs = maxOf(intervalMs, WIDE_MS)
    }

    companion object {
        /** The gap between this clock and the system server's reading of the same request. */
        private const val MARGIN_MS = 50L
        const val WIDE_MS = 1000L + MARGIN_MS

        /** The platform allows one screenshot per 333 ms, and one per second on Android 11. */
        fun intervalFor(sdk: Int): Long = if (sdk >= 31) 333L + MARGIN_MS else WIDE_MS
    }
}

/** What one attempt at a recorded still produced. */
internal sealed class StillResult {
    /** The agent had the screenshot slot. Nothing was captured and nothing is wrong. */
    object Skipped : StillResult()
    object Failed : StillResult()
    /** Encoded still, with the size of the screen it was taken from. */
    class Shot(val bytes: ByteArray, val width: Int, val height: Int) : StillResult()
}
