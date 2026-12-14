package vn.nhom2.lokap.core.notifications

import org.junit.Assert.*
import org.junit.Test
import vn.nhom2.lokap.domain.model.NotificationType

class PushNotificationPayloadTest {
    private val message = mapOf(
        "recipientId" to "recipient", "notificationId" to "message_123", "type" to "NEW_MESSAGE",
        "title" to "Tin nhắn mới", "body" to "Bạn có tin nhắn mới", "conversationId" to "alice_recipient"
    )

    @Test fun `message routes to stored conversation and is restricted to recipient`() {
        val payload = requireNotNull(PushNotificationPayload.fromData(message))
        assertEquals(PushDestination.CHAT, payload.destination)
        assertEquals("alice_recipient", payload.conversationId)
        assertTrue(payload.isForUser("recipient"))
        assertFalse(payload.isForUser("alice"))
        assertFalse(payload.isForUser(null))
        assertEquals(payload, PushNotificationPayload.fromData(payload.toData()))
    }

    @Test fun `missing destination IDs fall back to screens without guessing identifiers`() {
        assertEquals(PushDestination.INBOX, PushNotificationPayload.fromData(message - "conversationId")?.destination)
        assertEquals(PushDestination.NOTIFICATIONS, PushNotificationPayload.fromData(message + ("type" to "REACTION"))?.destination)
        assertEquals(PushDestination.FRIENDS, PushNotificationPayload.fromData(message + ("type" to "FRIEND_REQUEST"))?.destination)
        assertEquals(PushDestination.POST, PushNotificationPayload.fromData(message + mapOf("type" to "COMMENT", "postId" to "post_1"))?.destination)
    }

    @Test fun `reject missing identity unknown type and malformed document paths`() {
        assertNull(PushNotificationPayload.fromData(message - "recipientId"))
        assertNull(PushNotificationPayload.fromData(message - "notificationId"))
        assertNull(PushNotificationPayload.fromData(message + ("type" to "UNKNOWN")))
        assertNull(PushNotificationPayload.fromData(message + ("recipientId" to " ")))
        assertNull(PushNotificationPayload.fromData(message + ("notificationId" to "notifications/id")))
        assertNull(PushNotificationPayload.fromData(message + ("conversationId" to "../conversation")))
        assertNull(PushNotificationPayload.fromData(message + ("postId" to "bad\nvalue")))
        assertNull(PushNotificationPayload.fromData(message + ("postId" to "a".repeat(513))))
    }

    @Test fun `blank notification text uses safe defaults and long text is bounded`() {
        val defaults = requireNotNull(PushNotificationPayload.fromData(message - "title" - "body"))
        assertEquals("Lokap", defaults.title)
        assertEquals("Bạn có thông báo mới", defaults.body)
        val long = requireNotNull(PushNotificationPayload.fromData(message + mapOf("title" to "x".repeat(200), "body" to "a\nb")))
        assertEquals(100, long.title.length)
        assertEquals("a b", long.body)
        assertEquals(NotificationType.NEW_MESSAGE, long.type)
    }

    @Test fun `delivery history expires retries and has a fixed bound`() {
        val now = PushDeliveryHistory.RETENTION_MS * 3
        val entries = mapOf("expired" to 1L, "recent" to now - 1, "future" to now + PushDeliveryHistory.RETENTION_MS + 1)
        assertEquals(mapOf("recent" to now - 1), PushDeliveryHistory.recent(entries, now))
        val full = (0 until 600).associate { "id_$it" to now }
        val saved = PushDeliveryHistory.record(full, "new", now)
        assertEquals(PushDeliveryHistory.MAX_ENTRIES, saved.size)
        assertEquals(now, saved.getValue("new"))
    }
}
