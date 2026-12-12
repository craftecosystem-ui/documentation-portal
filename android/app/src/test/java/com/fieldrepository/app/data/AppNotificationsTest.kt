package com.fieldrepository.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNotificationsTest {
    private fun notice(id: String, read: Boolean = false) =
        AppNotificationDto(id = id, kind = "REVIEW_SENT_BACK", title = "Notice $id", read = read, createdAt = "2026-10-17T12:00:00Z")

    private fun page(vararg items: AppNotificationDto) = NotificationPageDto(items = items.toList(), unreadCount = items.count { !it.read })

    @Test
    fun `a mark made offline is not undone by the next sync`() {
        val local = NotificationInboxRules.markRead(NotificationInbox(userId = "u", items = listOf(notice("a"), notice("b"))), listOf("a"), "now")
        assertEquals(listOf("a"), local.pendingReadIds)
        val merged = NotificationInboxRules.merge(local, page(notice("a"), notice("b"), notice("c")), "later")
        assertEquals(listOf(true, false, false), merged.items.map { it.read })
        assertEquals(2, NotificationInboxRules.unread(merged))
        val all = NotificationInboxRules.markAllRead(merged, "now")
        assertFalse("an all-mark is queued as ids, never as all", all.pendingReadAll)
        assertEquals(listOf("a", "b", "c"), all.pendingReadIds.sorted())
        assertEquals(0, NotificationInboxRules.unread(NotificationInboxRules.merge(all, page(notice("a"), notice("b"), notice("c")), "x")))
        val body = NotificationInboxRules.replayBody(all)!!
        assertFalse(body.all)
        val replayed = NotificationInboxRules.replayed(all, body, sentLegacyAll = false)
        assertTrue(replayed.pendingReadIds.isEmpty())
        assertNull(NotificationInboxRules.replayBody(replayed))
    }

    @Test
    fun `a tap made while the replay is in flight is not wiped by it`() {
        val start = NotificationInbox(userId = "u", items = listOf(notice("a"), notice("x")), seeded = true)
        val before = NotificationInboxRules.markRead(start, listOf("a"), "t0")
        val sent = NotificationInboxRules.replayBody(before)!!
        assertEquals(listOf("a"), sent.ids)
        val during = NotificationInboxRules.markRead(before, listOf("x"), "t1")
        val after = NotificationInboxRules.replayed(during, sent, sentLegacyAll = false)
        assertEquals(listOf("x"), after.pendingReadIds)
        val merged = NotificationInboxRules.merge(after, page(notice("a", read = true), notice("x")), "t2")
        assertEquals(listOf(true, true), merged.items.map { it.read })
        assertEquals(listOf("x"), NotificationInboxRules.replayBody(merged)!!.ids)
    }

    @Test
    fun `a long queue is sent within the server's ceiling`() {
        val ids = (1..NotificationInboxRules.MAX_IDS_PER_MARK + 20).map { "n$it" }
        val inbox = NotificationInbox(userId = "u", pendingReadIds = ids)
        val body = NotificationInboxRules.replayBody(inbox)!!
        assertEquals(NotificationInboxRules.MAX_IDS_PER_MARK, body.ids.size)
        assertEquals(20, NotificationInboxRules.replayed(inbox, body, sentLegacyAll = false).pendingReadIds.size)
    }
}
