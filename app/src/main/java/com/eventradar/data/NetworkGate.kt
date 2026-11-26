package com.eventradar.data

/**
 * Lets network calls wait for the phone's connection instead of failing at once. Right after the
 * phone locks or unlocks, Android often drops the connection (and DNS) for several seconds to a
 * minute; requests made then fail with "Unable to resolve host".
 *
 * [await] waits until [isOnline] says the connection works again, up to [MAX_WAIT_MS]. If it
 * doesn't come back, the gate counts as offline and later calls give up at once instead of each
 * waiting a minute, so a refresh never hangs; the next working connection clears that.
 */
object NetworkGate {
    /** Set by the app (see Repository): true when Android reports a working internet connection. */
    @Volatile
    var isOnline: () -> Boolean = { true }

    const val MAX_WAIT_MS = 60_000L
    private const val POLL_MS = 1_000L

    @Volatile
    private var offline = false

    /** Waits for a working connection; false if there is none within [maxMs] (or we are known offline). */
    fun await(
        maxMs: Long = MAX_WAIT_MS,
        sleep: (Long) -> Unit = { Thread.sleep(it) },
        clock: () -> Long = { System.currentTimeMillis() },
    ): Boolean {
        if (isOnline()) {
            offline = false
            return true
        }
        if (offline) return false
        val end = clock() + maxMs
        while (clock() < end) {
            sleep(POLL_MS)
            if (isOnline()) return true
        }
        offline = true
        return false
    }

    /** For tests. */
    internal fun reset() {
        offline = false
        isOnline = { true }
    }
}
