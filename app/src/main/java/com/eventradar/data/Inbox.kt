package com.eventradar.data

/**
 * One notification the app sent (or would have sent while you were looking at the app), kept so
 * you can read it later in the inbox (the bell in the top bar).
 */
data class InboxEntry(
    /** Unique per notification, e.g. "result|DELL|2026-11-24". */
    val key: String,
    val title: String,
    val text: String,
    val timeMillis: Long,
    val read: Boolean = false,
)

object Inbox {
    const val KEEP = 100

    /** Adds new entries (ignoring keys already in the inbox), newest first, at most [KEEP]. */
    fun add(inbox: List<InboxEntry>, entries: List<InboxEntry>): List<InboxEntry> {
        val known = inbox.map { it.key }.toSet()
        return (entries.filter { it.key !in known } + inbox)
            .sortedByDescending { it.timeMillis }
            .take(KEEP)
    }

    fun unread(inbox: List<InboxEntry>) = inbox.count { !it.read }

    fun markAllRead(inbox: List<InboxEntry>) = inbox.map { it.copy(read = true) }
}
