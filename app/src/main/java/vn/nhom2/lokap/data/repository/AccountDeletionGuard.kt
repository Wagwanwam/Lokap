package vn.nhom2.lokap.data.repository

import vn.nhom2.lokap.domain.collab.TripAccount
import vn.nhom2.lokap.domain.repository.AuthStoreException

/**
 * true = relay đã xoá xong và báo ok. false = relay không dùng được, app tự xoá phần của mình.
 * Relay từ chối thì ném lỗi: không được lùi về tự xoá, nếu không lời từ chối không có tác dụng.
 */
internal fun deletedByRelay(code: Int, ok: Boolean, error: String?): Boolean = when {
    code == 200 && ok -> true
    code == 401 && error == "requires_recent_login" -> throw AuthStoreException.RecentLoginRequired()
    code == 409 -> throw AuthStoreException.OwnsTrips()
    else -> false
}

internal suspend fun requireNoOwnedTrips(trips: TripAccount, uid: String) {
    if (trips.owned(uid).isNotEmpty()) throw AuthStoreException.OwnsTrips()
}

internal suspend fun requireNoTripData(trips: TripAccount, uid: String) {
    if (trips.joined(uid)) throw AuthStoreException.TripCleanupPending()
}
