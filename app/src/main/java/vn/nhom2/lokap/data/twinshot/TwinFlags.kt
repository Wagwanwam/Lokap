package vn.nhom2.lokap.data.twinshot

/**
 * Push TwinShot (CONTRACT §2.7). Bật từ 16/12/2026: relay production (deploy 15/12 23:28) có đúng `src/push.js`
 * với 3 loại TWINSHOT_* chữ cố định, đã đối chiếu SHA-1 từng file với bản deploy.
 */
object TwinFlags {
    const val PUSH_ENABLED = true
}
