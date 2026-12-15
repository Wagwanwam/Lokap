package vn.nhom2.lokap.core.navigation

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Route thiếu @Serializable chỉ crash lúc điều hướng trên máy, nên kiểm từng route ở đây. */
class CollabRoutesTest {

    private inline fun <reified T : Route> roundTrip(route: T) {
        val serializer: KSerializer<T> = serializer()
        val decoded = Json.decodeFromString(serializer, Json.encodeToString(serializer, route))
        assertEquals(route, decoded)
    }

    @Test
    fun everyCollabRouteSerializes() {
        roundTrip(StudioHomeRoute)
        roundTrip(StudioBookRoute(bookId = "book-1"))
        roundTrip(StudioBookRoute(bookId = "book-1", tripId = "trip-1"))
        roundTrip(StudioTripRoute(tripId = "trip-1"))
        roundTrip(TripsRoute)
        roundTrip(TripRoute(tripId = "trip-1"))
        roundTrip(TripJoinRoute(token = "abc123"))
        roundTrip(TripAddPhotoRoute(imagePath = "/data/user/0/vn.nhom2.lokap/cache/a b.jpg"))
        roundTrip(TwinShotRoute)
        roundTrip(TwinShotSessionRoute(sessionId = "s-1"))
    }

    @Test
    fun unknownPushTypeFallsBack() {
        assertNull(collabPushTarget("TRIP_INVITE", emptyMap()))
    }
}
