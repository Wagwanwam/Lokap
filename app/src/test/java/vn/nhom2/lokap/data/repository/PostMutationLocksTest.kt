package vn.nhom2.lokap.data.repository

import com.google.firebase.Timestamp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PostMutationLocksTest {
    @Test fun `caption saved during image transfer is read before commit`() = runTest {
        val locks = PostMutationLocks()
        val resume = CompletableDeferred<Unit>()
        var caption = "before"
        val posting = async(start = CoroutineStart.UNDISPATCHED) {
            resume.await()
            locks.run("photo") { caption }
        }
        locks.run("photo") { caption = "after" }
        resume.complete(Unit)
        assertEquals("after", posting.await())
    }

    @Test fun `delete waits for commit of the same photo without stalling unrelated photos`() = runTest {
        val locks = PostMutationLocks()
        val resume = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val sending = async(start = CoroutineStart.UNDISPATCHED) {
            locks.run("photo") {
                resume.await()
                events += "sent"
            }
        }
        val deleting = async(start = CoroutineStart.UNDISPATCHED) {
            locks.run("photo") { events += "deleted" }
        }
        assertFalse(deleting.isCompleted)
        locks.run("other") { events += "other" }
        resume.complete(Unit)
        sending.await()
        deleting.await()
        assertEquals(listOf("other", "sent", "deleted"), events)
    }

    @Test fun `cancelled caller cannot break serialization of remaining work`() = runTest {
        val locks = PostMutationLocks()
        val resume = CompletableDeferred<Unit>()
        val owner = async(start = CoroutineStart.UNDISPATCHED) {
            locks.run("p") { resume.await() }
        }
        val cancelled = async(start = CoroutineStart.UNDISPATCHED) {
            locks.run("p") { error("cancelled work should never start") }
        }
        cancelled.cancelAndJoin()
        val after = async(start = CoroutineStart.UNDISPATCHED) {
            locks.run("p") { "ok" }
        }
        assertFalse(after.isCompleted)
        resume.complete(Unit)
        owner.await()
        assertEquals("ok", after.await())
    }

    @Test fun `later friendships cannot open earlier photos or scheduled posts`() {
        val viewers = listOf("me", "then", "recent", "removed", "legacy")
        val since = mapOf("then" to Timestamp(1L, 0), "recent" to Timestamp(3L, 0), "legacy" to null, "new" to null)
        val revoke = viewersToRevoke(viewers, "me", since, Timestamp(2L, 0), null)
        assertEquals(listOf("recent", "removed"), revoke)
        assertEquals(listOf("me", "then", "legacy"), viewers - revoke.toSet())
    }

    @Test fun `direct photo loses access after unfriend and never acquires another viewer`() {
        val viewers = listOf("me", "peer", "other")
        val since = mapOf("other" to Timestamp(1L, 0))
        val revoke = viewersToRevoke(viewers, "me", since, Timestamp(2L, 0), "peer")
        assertEquals(listOf("peer", "other"), revoke)
        val stillFriends = since + ("peer" to Timestamp(1L, 0))
        assertEquals(listOf("other"), viewersToRevoke(viewers, "me", stillFriends, Timestamp(2L, 0), "peer"))
    }
}
