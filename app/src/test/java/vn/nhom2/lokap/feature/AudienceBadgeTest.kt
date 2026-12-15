package vn.nhom2.lokap.feature

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Public
import org.junit.Assert.assertEquals
import org.junit.Test
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.feature.post.badgeIcon
import vn.nhom2.lokap.feature.post.badgeLabel

class AudienceBadgeTest {
    @Test
    fun directPhotoShowsPrivateLock() {
        assertEquals("Riêng tư", Audience.DIRECT.badgeLabel)
        assertEquals(Icons.Filled.Lock, Audience.DIRECT.badgeIcon)
    }

    @Test
    fun friendsPhotoKeepsPeopleBadge() {
        assertEquals("Bạn bè", Audience.FRIENDS.badgeLabel)
        assertEquals(Icons.Filled.People, Audience.FRIENDS.badgeIcon)
    }

    @Test
    fun publicPhotoKeepsGlobeBadge() {
        assertEquals("Công khai", Audience.PUBLIC.badgeLabel)
        assertEquals(Icons.Filled.Public, Audience.PUBLIC.badgeIcon)
    }
}
