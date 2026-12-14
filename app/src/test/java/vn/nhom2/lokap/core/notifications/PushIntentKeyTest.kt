package vn.nhom2.lokap.core.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Intent mở thông báo chỉ hợp lệ khi kèm đúng khoá bí mật của máy. */
class PushIntentKeyTest {
    @Test fun `chi nhan dung khoa`() {
        val key = PushNotificationIntents.newKey()
        assertTrue(PushNotificationIntents.keyMatches(key, key))
        assertFalse(PushNotificationIntents.keyMatches(key, null))
        assertFalse(PushNotificationIntents.keyMatches(key, ""))
        assertFalse(PushNotificationIntents.keyMatches(key, key.dropLast(1)))
        assertFalse(PushNotificationIntents.keyMatches(key, PushNotificationIntents.newKey()))
        assertFalse(PushNotificationIntents.keyMatches("", ""))
    }

    @Test fun `khoa ngau nhien du dai`() {
        val a = PushNotificationIntents.newKey()
        val b = PushNotificationIntents.newKey()
        assertNotEquals(a, b)
        assertEquals(43, a.length) // 32 byte Base64 không đệm
    }
}
