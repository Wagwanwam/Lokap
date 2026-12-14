package vn.nhom2.lokap.data.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedVisibilityTest {
    private val connected = FeedVisibility("a", mapOf("b" to 10L), emptySet())
    private val removed = connected.copy(friendsSince = emptyMap())

    @Test fun unfriendHidesFriendFeedAndKeepsReleasedPublicPhotosInExplore() {
        assertFalse(removed.canSee("b", 20, true, 30, true, 40))
        assertFalse(removed.canSee("b", 20, false, null, false, 40))
        assertFalse(removed.canSee("b", 20, true, 50, false, 40))
        assertTrue(removed.canSee("b", 20, true, 30, false, 40))
        assertFalse(removed.canSeeReposter("b"))
    }

    @Test fun exclusionOverridesStaleFriendshipForBothFeedsAndReposts() {
        val blocked = connected.copy(excluded = setOf("b"))
        assertFalse(blocked.canSee("b", 20, true, 30, true, 40))
        assertFalse(blocked.canSee("b", 20, true, 30, false, 40))
        assertFalse(blocked.canSee("b", 20, false, null, true, 40))
        assertFalse(blocked.canSeeReposter("b"))
        assertTrue(blocked.canSee("c", 20, true, 30, false, 40))
        assertTrue(blocked.canSee("a", 20, false, null, true, 40))
    }

    @Test fun refriendingDoesNotRestoreOldCachedPrivatePosts() {
        assertFalse(connected.canSee("b", 5, false, null, false))
        assertFalse(connected.canSee("b", 5, true, 10, true))
        assertTrue(connected.canSee("b", 20, false, null, true))
        assertTrue(connected.canSeeReposter("b"))
    }

    @Test fun noPeerPhotosBeforeCurrentSessionHasConfirmedRelationships() {
        val starting = connected.copy(friendsSince = null)
        assertFalse(starting.canSee("b", 20, true, 30, false, 40))
        assertFalse(starting.canSeeReposter("b"))
        assertTrue(starting.canSee("a", 20, false, null, true, 40))
        assertFalse(starting.copy(uid = null).canSee("a", 20, true, 30, false, 40))
    }
}
