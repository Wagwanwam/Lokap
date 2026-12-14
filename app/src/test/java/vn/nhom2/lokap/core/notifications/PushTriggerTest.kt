package vn.nhom2.lokap.core.notifications

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class PushTriggerTest {
    private fun items(body: String) = Json.parseToJsonElement(body).jsonObject.getValue("items").jsonArray.map {
        it.jsonObject.getValue("recipientId").jsonPrimitive.content to it.jsonObject.getValue("notificationId").jsonPrimitive.content
    }

    @Test fun `one message becomes one relay call with only IDs`() {
        val batches = PushTrigger.batches(listOf("bob" to "message_m1"))
        assertEquals(1, batches.size)
        assertEquals("push_bob_message_m1", batches[0].first)
        assertEquals(listOf("bob" to "message_m1"), items(batches[0].second))
        assertEquals(setOf("items"), Json.parseToJsonElement(batches[0].second).jsonObject.keys)
    }

    @Test fun `new photo fan-out is deduplicated and split at the relay limit`() {
        val recipients = (1..PushTrigger.MAX_ITEMS + 1).map { "friend$it" to "post_p1" }
        val batches = PushTrigger.batches(recipients + recipients.first())
        assertEquals(2, batches.size)
        assertEquals(recipients, batches.flatMap { items(it.second) })
        assertEquals(listOf("push_friend1_post_p1", "push_friend51_post_p1"), batches.map { it.first })
    }

    @Test fun `nothing to send makes no call`() {
        assertEquals(emptyList<Pair<String, String>>(), PushTrigger.batches(emptyList()))
    }
}
