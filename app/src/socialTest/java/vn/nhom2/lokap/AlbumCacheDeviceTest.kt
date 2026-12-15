package vn.nhom2.lokap

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhom2.lokap.data.local.LokapDatabase
import vn.nhom2.lokap.data.local.PostEntity
import vn.nhom2.lokap.data.local.ReportedPostStore

/** Dùng Room trong bộ nhớ và mã tài khoản thử ngẫu nhiên, không truy cập mạng. */
@RunWith(AndroidJUnit4::class)
class AlbumCacheDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun regionRefreshPurgesStaleLinkedPhotoButPreservesUnpublishedItems() = runBlocking {
        val room = Room.inMemoryDatabaseBuilder(context, LokapDatabase::class.java).build()
        try {
            val dao = room.postDao()
            val linked = PostEntity(
                id = "stale", authorId = "other", authorUsername = "other", authorDisplayName = "Other",
                authorAvatarUrl = null, imagePath = "", localImagePath = null, remoteImageUrl = null,
                caption = null, audience = "PUBLIC", locationLevel = "PLACE", provinceCode = "da-nang",
                provinceName = "Đà Nẵng", wardCode = "hai-chau", wardName = null, placeId = null,
                placeName = "QA", landmarkId = "lm", displayLat = 16.05, displayLng = 108.21,
                takenAt = 1L, publicVisibleAt = 10L, createdAt = 1L, reactionsJson = "[]", myReaction = null,
                sendState = "SENT", inFriendFeed = true, inPublicFeed = true
            )
            val preserved = listOf(
                linked.copy(id = "valid"),
                linked.copy(id = "pending", sendState = "PENDING"),
                linked.copy(id = "scheduled", publicVisibleAt = 11L),
                linked.copy(id = "mine", authorId = "me"),
                linked.copy(id = "private", audience = "DIRECT"),
                linked.copy(id = "elsewhere", provinceCode = "hue", wardCode = "other")
            )
            dao.upsertAll(preserved + linked)
            dao.deleteStaleByRegion("da-nang", false, "me", 10L, listOf("valid"))
            assertNull(dao.getById("stale"))
            preserved.forEach { assertEquals(it, dao.getById(it.id)) }
            dao.deleteStaleByRegion("hai-chau", true, "me", 10L, emptyList())
            assertNull(dao.getById("valid"))
            assertNotNull(dao.getById("elsewhere"))
            assertNotNull(dao.getById("scheduled"))
        } finally {
            room.close()
        }
    }

    @Test fun reportedLandmarksSurviveReopenAndStayAccountScoped() {
        val user = UUID.randomUUID().toString()
        val store = ReportedPostStore(context)
        try {
            store.addLandmark(user, "lm")
            val reopened = ReportedPostStore(context)
            assertEquals(setOf("lm"), reopened.landmarkIds(user))
            assertTrue(reopened.landmarkIds(user + "-other").isEmpty())
            assertTrue(reopened.ids(user).isEmpty())
        } finally {
            store.clear(user)
        }
        assertTrue(store.landmarkIds(user).isEmpty())
    }
}
