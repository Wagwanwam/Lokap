package vn.nhom2.lokap.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.cos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import vn.nhom2.lokap.data.remote.toAppException
import vn.nhom2.lokap.domain.model.Place
import vn.nhom2.lokap.domain.model.Province
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.repository.DeviceLocation
import vn.nhom2.lokap.domain.repository.LocationRepository
import vn.nhom2.lokap.domain.repository.ResolvedRegion

/**
 * Vị trí hiện tại bằng Fused Location Provider (Google Play services), tên tỉnh/phường và tìm địa điểm bằng
 * VietMap API. Chưa có key VietMap: đoán tỉnh theo tâm gần nhất (không có phường), tìm địa điểm báo chưa khả dụng.
 */
@Singleton
class FusedLocationRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vietMap: VietMapApi
) : LocationRepository, PublicPlaceSearch {

    private val fused by lazy { LocationServices.getFusedLocationProviderClient(context) }

    @SuppressLint("MissingPermission") // đã kiểm tra quyền ngay bên dưới
    override suspend fun currentLocation(): Result<DeviceLocation> = call {
        if (!hasPermission()) throw AppException("Chưa cấp quyền vị trí")
        val cts = CancellationTokenSource()
        // Cân bằng pin: độ chính xác ~100 m là đủ để biết phường; GPS tắt thì dùng vị trí gần nhất đã biết
        val fresh = withTimeoutOrNull(LOCATION_TIMEOUT_MS) {
            fused.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token).await(cts)
        }
        // Vị trí cũ (vd từ chiều qua, ở tỉnh khác) sẽ gắn sai tỉnh/phường: chỉ nhận vị trí ≤ 10 phút
        val location = fresh ?: fused.lastLocation.await()?.takeIf(::isRecent)
            ?: throw AppException("Không lấy được vị trí. Bật định vị rồi thử lại.")
        // Vị trí từ ứng dụng giả lập: không gắn tỉnh/phường giả vào bài và Dấu chân
        if (isMock(location)) throw AppException("Máy đang dùng vị trí giả lập. Tắt ứng dụng giả lập rồi thử lại.")
        DeviceLocation(
            lat = location.latitude,
            lng = location.longitude,
            accuracyM = if (location.hasAccuracy()) location.accuracy else null,
            fixElapsedMs = fixElapsedMs(location)
        ).also { last = it }
    }

    @Volatile private var last: DeviceLocation? = null

    override fun lastFix(): DeviceLocation? = last

    /** Lúc có vị trí theo đồng hồ khởi động; vị trí cũ không có mốc này thì quy đổi từ giờ thường. */
    private fun fixElapsedMs(location: Location): Long =
        if (location.elapsedRealtimeNanos > 0L) location.elapsedRealtimeNanos / 1_000_000L
        else SystemClock.elapsedRealtime() - (System.currentTimeMillis() - location.time)

    override suspend fun resolveRegion(lat: Double, lng: Double): Result<ResolvedRegion> = call {
        val fromVietMap = if (vietMap.isConfigured) {
            // Có VietMap mà gọi lỗi: báo lỗi để người dùng thử lại hoặc chọn "Toàn quốc", không đoán tỉnh gần nhất
            // (ở gần ranh giới, tâm gần nhất thường là tỉnh bên cạnh).
            try {
                vietMap.reverse(lat, lng)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw AppException("Không xác định được tỉnh/thành từ vị trí. Kiểm tra mạng rồi thử lại.", cause = e)
            }
        } else {
            null
        }
        val cityName = fromVietMap?.boundaries?.firstOrNull { it.type == 0 }
        val ward = fromVietMap?.boundaries?.firstOrNull { it.type == 2 }
        val province = if (vietMap.isConfigured) {
            cityName?.let { findProvince(it.name.ifBlank { it.fullName }) }
                ?: throw AppException("Không xác định được tỉnh/thành của vị trí này")
        } else {
            // Chưa cấu hình VietMap (CLAUDE.md): đoán theo tâm tỉnh gần nhất, không có phường
            nearestProvince(lat, lng)
        }
        ResolvedRegion(
            provinceCode = province.code,
            provinceName = province.name,
            wardCode = ward?.let { "${province.code}.${slug(it.fullName.ifBlank { it.name })}" },
            wardName = ward?.fullName?.ifBlank { ward.name }
        )
    }

    override suspend fun searchPlaces(query: String, near: DeviceLocation?): Result<List<Place>> =
        search(query, near, publicOnly = false)

    // Lớp POI: VietMap không trả số nhà nên không chọn được nhà riêng làm điểm công khai
    override suspend fun searchPublicPlaces(query: String, near: DeviceLocation?): Result<List<Place>> =
        search(query, near, publicOnly = true)

    private suspend fun search(query: String, near: DeviceLocation?, publicOnly: Boolean): Result<List<Place>> = call {
        val q = query.trim()
        if (q.length < 2) return@call emptyList()
        if (!vietMap.isConfigured) throw AppException("Tìm địa điểm hiện chưa khả dụng")
        // Không dùng layers=POI: lớp đó bỏ mất địa danh như "Cầu Rồng" (đã thử API thật 14/12). Chỉ bỏ số nhà.
        vietMap.autocomplete(q, near?.lat, near?.lng)
            .filterNot { publicOnly && isPrivateAddress(it.name.ifBlank { it.display }, it.categories) }
            .map { result ->
            Place(
                id = result.refId,
                name = result.name.ifBlank { result.display },
                address = result.address,
                lat = Double.NaN,
                lng = Double.NaN
            )
        }
    }

    override suspend fun placeDetail(place: Place): Result<Place> = call {
        if (!place.lat.isNaN() && !place.lng.isNaN()) return@call place
        val detail = vietMap.place(place.id)
        if (detail.lat.isNaN() || detail.lng.isNaN()) throw AppException("Không lấy được vị trí của địa điểm này")
        place.copy(lat = detail.lat, lng = detail.lng)
    }

    private fun hasPermission(): Boolean =
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION).any {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

    @Suppress("DEPRECATION") // isFromMockProvider là cách duy nhất trước Android 12
    private fun isMock(location: Location): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) location.isMock else location.isFromMockProvider

    /** Tuổi theo đồng hồ khởi động (không bị đổi giờ máy làm lệch); thiếu thì dùng giờ thường. */
    private fun isRecent(location: Location): Boolean {
        val ageMs = if (location.elapsedRealtimeNanos > 0L) {
            (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000L
        } else {
            System.currentTimeMillis() - location.time
        }
        return isFreshFix(ageMs)
    }

    /** "Thành phố Đà Nẵng" / "Đà Nẵng" → tỉnh trong danh mục 34 tỉnh. */
    private fun findProvince(name: String): Province? {
        val key = slug(name).removePrefix("thanh-pho-").removePrefix("tinh-").removePrefix("tp-")
        return ProvinceCatalog.allProvinces.firstOrNull { slug(it.name).removePrefix("thanh-pho-") == key }
    }

    private fun nearestProvince(lat: Double, lng: Double): Province =
        ProvinceCatalog.allProvinces.minBy { p ->
            val dLat = p.lat - lat
            val dLng = (p.lng - lng) * cos(Math.toRadians(lat))
            dLat * dLat + dLng * dLng
        }

    private inline fun <T> call(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(
            if (e is VietMapException) AppException("Dịch vụ bản đồ đang lỗi (mã ${e.httpCode}), thử lại sau") else e.toAppException()
        )
    }

    companion object {
        private const val LOCATION_TIMEOUT_MS = 10_000L
        internal const val MAX_LAST_LOCATION_AGE_MS = 10 * 60_000L

        /** Vị trí đã biết còn dùng được không; tuổi âm (đồng hồ lệch) cũng không tin. */
        internal fun isFreshFix(ageMs: Long): Boolean = ageMs in 0..MAX_LAST_LOCATION_AGE_MS

        /** "Phường Hải Châu" → "phuong-hai-chau". */
        fun slug(text: String): String =
            Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
                .replace('đ', 'd')
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
    }
}
