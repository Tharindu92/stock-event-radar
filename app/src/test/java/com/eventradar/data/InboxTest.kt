package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Test

class InboxTest {
    private fun e(key: String, t: Long) = InboxEntry(key, "title $key", "text", t)

    @Test
    fun newestFirstWithoutDuplicates() {
        var inbox = Inbox.add(emptyList(), listOf(e("a", 1), e("b", 2)))
        inbox = Inbox.add(inbox, listOf(e("b", 3), e("c", 4))) // "b" again is ignored
        assertEquals(listOf("c", "b", "a"), inbox.map { it.key })
        assertEquals(3, Inbox.unread(inbox))
        assertEquals(0, Inbox.unread(Inbox.markAllRead(inbox)))
    }

    @Test
    fun keepsTheNewestHundred() {
        val many = (1..150).map { e("k$it", it.toLong()) }
        val inbox = Inbox.add(emptyList(), many)
        assertEquals(Inbox.KEEP, inbox.size)
        assertEquals("k150", inbox.first().key)
    }
}
