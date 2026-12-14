package vn.nhom2.lokap.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.model.AppSettingsData
import vn.nhom2.lokap.domain.model.LocationLevel

class FirestoreSettingsChangesTest {
    private val initial = AppSettingsData()

    @Test
    fun staleSessionDoesNotOverwriteAnotherDevicesChanges() {
        val one = initial.copy(notifyMessages = false).changesFrom(initial)
        val two = initial.copy(notifyNewPhotos = false).changesFrom(initial)
        assertEquals(mapOf("notifyMessages" to false), one)
        assertEquals(mapOf("notifyNewPhotos" to false), two)
        assertEquals(mapOf("notifyMessages" to false, "notifyNewPhotos" to false), one + two)
    }

    @Test
    fun writesOnlyThePrivacyFieldsThatChanged() {
        val hidden = initial.copy(showOnline = false, defaultLocationLevel = LocationLevel.COUNTRY)
        assertEquals(
            mapOf("showOnline" to false, "defaultLocationLevel" to "COUNTRY"),
            hidden.changesFrom(initial)
        )
        assertEquals(mapOf("showOnline" to true), hidden.copy(showOnline = true).changesFrom(hidden))
    }

    @Test
    fun unchangedSettingsDoNotGenerateWrites() {
        assertTrue(initial.copy().changesFrom(initial).isEmpty())
        val updated = initial.copy(notifyFriendRequests = false, notifyReactions = false)
        assertEquals(mapOf("notifyFriendRequests" to false, "notifyReactions" to false), updated.changesFrom(initial))
    }
}
