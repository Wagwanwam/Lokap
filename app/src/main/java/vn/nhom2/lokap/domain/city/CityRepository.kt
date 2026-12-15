package vn.nhom2.lokap.domain.city

import kotlinx.coroutines.flow.Flow
import vn.nhom2.lokap.domain.model.Landmark

/** Mở một tư liệu: có thể đã bị rút hoặc không còn quyền xem (A06, mở từ thông báo cũ). */
sealed interface HistoryLoad {
    data object Loading : HistoryLoad
    data class Loaded(val item: HistoryItem) : HistoryLoad
    /** Không tồn tại, đã rút hoặc rules từ chối: màn chỉ báo "không còn", không lộ lý do. */
    data object Gone : HistoryLoad
}

/**
 * Tư liệu địa danh (Đợt 4a). Mọi danh sách công khai chỉ chứa tư liệu đã duyệt; tư liệu chờ duyệt chỉ
 * tác giả và người duyệt thấy. Ảnh gửi đi là bản sao đã bỏ EXIF/GPS, không bao giờ trỏ ngược về bài gốc.
 */
interface CityRepository {
    /** Tư liệu đã duyệt của địa danh, đã lọc người chặn hai phía. Tối đa [ApprovedHistory.LIMIT]. */
    fun observeApproved(landmarkId: String): Flow<ApprovedHistory>

    fun observeItem(landmarkId: String, historyId: String): Flow<HistoryLoad>

    /** Tư liệu mình đã gửi, mọi trạng thái, mới nhất trước. */
    fun observeMine(): Flow<List<HistoryItem>>

    /** Nháp trên máy của tài khoản đang đăng nhập. */
    fun observeDrafts(): Flow<List<HistoryDraft>>

    /** Hàng chờ duyệt (chờ lâu nhất trước). Người thường nhận lỗi quyền. */
    fun observeQueue(): Flow<List<HistoryItem>>

    fun observeReports(): Flow<List<HistoryReport>>

    suspend fun isReviewer(): Boolean

    /** Chép ảnh chọn từ máy thành nháp: xoay đúng chiều, thu nhỏ, bỏ EXIF/GPS. */
    suspend fun createDraft(landmarkId: String, landmarkName: String, imageUri: String): Result<HistoryDraft>

    suspend fun draft(id: String): HistoryDraft?

    suspend fun saveDraft(id: String, content: HistoryContent)

    suspend fun deleteDraft(id: String)

    /** Gửi nháp đi duyệt; trả về id tư liệu. Gửi xong thì xoá nháp và ảnh trên máy. */
    suspend fun submit(draftId: String): Result<String>

    /** Bổ sung sau khi người duyệt yêu cầu: phiên bản mới, giữ nguyên ảnh. */
    suspend fun resubmit(item: HistoryItem, content: HistoryContent): Result<Unit>

    /** [item].version là phiên bản người duyệt đang xem; tác giả đã gửi bản mới thì lệnh bị từ chối. */
    suspend fun review(item: HistoryItem, approve: Boolean, note: String?): Result<Unit>

    suspend fun withdraw(item: HistoryItem, reason: String?): Result<Unit>

    suspend fun report(item: HistoryItem, reason: String): Result<Unit>

    suspend fun dismissReport(report: HistoryReport): Result<Unit>

    // ---------- Đợt 4b · hồ sơ nơi ----------

    /** Mọi hồ sơ nơi (tối đa 500), theo landmarkId. */
    fun observeProfiles(): Flow<Map<String, PlaceProfile>>

    fun observeProfile(landmarkId: String): Flow<PlaceProfile?>

    /** Người duyệt lưu hồ sơ kèm một dòng lịch sử. */
    suspend fun saveProfile(profile: PlaceProfile, note: String?): Result<Unit>

    /**
     * Tạo địa danh kế tiếp ở cùng địa chỉ (mã VietMap + "#2") rồi nối hai hồ sơ: nơi cũ (đã đóng cửa, phá dỡ
     * hoặc chuyển đi) trỏ tới nơi mới, nơi mới đang mở và trỏ ngược lại. Trả về id địa danh mới.
     */
    suspend fun createSuccessor(old: Landmark, oldProfile: PlaceProfile, newName: String): Result<String>

    // ---------- Đợt 4c · chụp tiếp góc này ----------

    /** Lời nhờ gửi và nhận với bạn bè hiện tại (không lẫn người đã huỷ bạn hoặc chặn), mới nhất trước. */
    fun observeReshootInbox(): Flow<List<ReshootRequest>>

    fun observeReshoot(requestId: String): Flow<ReshootLoad>

    fun observeReplies(requestId: String): Flow<List<ReshootReply>>

    /** Nhờ bạn [toId] chụp tiếp góc của tư liệu đã duyệt [item] (phải cho phép chụp tiếp). Trả về id lời nhờ. */
    suspend fun sendReshoot(item: HistoryItem, landmarkName: String, toId: String, message: String): Result<String>

    suspend fun respondReshoot(request: ReshootRequest, status: ReshootStatus): Result<Unit>

    /**
     * Gửi ảnh vừa chụp ([capturePath], file tạm trong cache) chỉ cho người kia. Người được nhờ chưa nhận thì nhận
     * luôn trong cùng lệnh ghi. Ảnh được vẽ lại (bỏ EXIF/GPS) trước khi tải lên. Không tạo tư liệu công khai.
     */
    suspend fun replyReshoot(request: ReshootRequest, capturePath: String, angle: ReshootAngle, note: String): Result<Unit>

    /** Người nhờ rút lời nhờ. */
    suspend fun cancelReshoot(request: ReshootRequest): Result<Unit>
}
