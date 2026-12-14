package vn.nhom2.lokap.testcase

import androidx.compose.ui.graphics.Color
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.core.common.formatTimeAgo
import vn.nhom2.lokap.core.designsystem.adaptive.WidthClass
import vn.nhom2.lokap.core.designsystem.adaptive.WindowClass
import vn.nhom2.lokap.core.designsystem.adaptive.photoGridColumns
import vn.nhom2.lokap.core.designsystem.adaptive.widthClassOf
import vn.nhom2.lokap.core.designsystem.theme.contrastRatio
import vn.nhom2.lokap.core.designsystem.theme.readableOn
import vn.nhom2.lokap.core.image.CloudinaryImagePolicy
import vn.nhom2.lokap.data.fake.SampleData
import vn.nhom2.lokap.data.remote.CloudinaryException
import vn.nhom2.lokap.data.remote.isNetworkError
import vn.nhom2.lokap.data.remote.isRetryable
import vn.nhom2.lokap.data.remote.toAppException
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.FriendCode
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.feature.auth.AuthValidators
import vn.nhom2.lokap.feature.auth.PasswordStrength
import vn.nhom2.lokap.feature.post.canMessageAbout
import vn.nhom2.lokap.feature.post.canRepost
import vn.nhom2.lokap.feature.settings.SettingsValidators

/*
 * 100 test case bổ sung (đợt 3, 29/11/2026): 92 ca ở file này + 8 ca QX3–QX10 trong firebase/tests/rules.test.js.
 * Mỗi ca có 1 dòng "TC | Mã | Loại | Dữ liệu vào | Kết quả mong đợi" để xuất ra bảng test case.
 * Tên hàm bắt đầu bằng mã ca để ghép với kết quả JUnit.
 */

private const val EMAIL_SAI = "Email sai định dạng (ví dụ: ban@lokap.vn)"
private const val USERNAME_SAI = "Chỉ dùng chữ thường"
private const val SDT_SAI = "Số điện thoại không hợp lệ"

/** Đăng nhập: kiểm tra email và mật khẩu ở màn Đăng nhập. */
class DangNhapTestCase {
    private fun email(s: String) = AuthValidators.validateEmail(s)

    /** TC | DN8 | Biên | Email " ban@lokap.vn " (dư khoảng trắng) | Hợp lệ, tự cắt khoảng trắng */
    @Test fun DN8_email_du_khoang_trang_van_hop_le() = assertNull(email("  ban@lokap.vn  "))

    /** TC | DN9 | Sai | Email: ban@@lokap.vn | "Email sai định dạng" */
    @Test fun DN9_email_hai_dau_a_cong() = assertEquals(EMAIL_SAI, email("ban@@lokap.vn"))

    /** TC | DN10 | Sai | Email: ban@lokap (thiếu đuôi .vn) | "Email sai định dạng" */
    @Test fun DN10_email_thieu_duoi_ten_mien() = assertEquals(EMAIL_SAI, email("ban@lokap"))

    /** TC | DN11 | Biên | Email: ban@lokap.v (đuôi 1 chữ) | "Email sai định dạng" */
    @Test fun DN11_email_duoi_mot_chu() = assertEquals(EMAIL_SAI, email("ban@lokap.v"))

    /** TC | DN12 | Đúng | Email: ban.le@lokap.edu.vn | Hợp lệ */
    @Test fun DN12_email_ten_mien_nhieu_cap() = assertNull(email("ban.le@lokap.edu.vn"))

    /** TC | DN13 | Sai | Email: .ban@lokap.vn (chấm ở đầu) | "Email sai định dạng" */
    @Test fun DN13_email_cham_o_dau() = assertEquals(EMAIL_SAI, email(".ban@lokap.vn"))

    /** TC | DN14 | Sai | Email: ban..le@lokap.vn (2 dấu chấm liền) | "Email sai định dạng" */
    @Test fun DN14_email_hai_dau_cham_lien() = assertEquals(EMAIL_SAI, email("ban..le@lokap.vn"))

    /** TC | DN15 | Biên | Phần trước @ dài 64 ký tự | Hợp lệ */
    @Test fun DN15_email_phan_truoc_64_ky_tu() = assertNull(email("a".repeat(64) + "@lokap.vn"))

    /** TC | DN16 | Biên | Phần trước @ dài 65 ký tự | "Email sai định dạng" */
    @Test fun DN16_email_phan_truoc_65_ky_tu() = assertEquals(EMAIL_SAI, email("a".repeat(65) + "@lokap.vn"))

    /** TC | DN17 | Sai | Email: ban@-lokap.vn | "Email sai định dạng" */
    @Test fun DN17_email_ten_mien_bat_dau_gach_ngang() = assertEquals(EMAIL_SAI, email("ban@-lokap.vn"))

    /** TC | DN18 | Sai | Email: ban@lokap.123 (đuôi là số) | "Email sai định dạng" */
    @Test fun DN18_email_duoi_la_so() = assertEquals(EMAIL_SAI, email("ban@lokap.123"))

    /** TC | DN19 | Trống | Email chỉ có dấu cách | "Email không được để trống" */
    @Test fun DN19_email_chi_co_dau_cach() = assertEquals("Email không được để trống", email("    "))

    /** TC | DN20 | Trống | Mật khẩu trống khi đăng nhập | "Mật khẩu không được để trống" */
    @Test fun DN20_mat_khau_dang_nhap_trong() =
        assertEquals("Mật khẩu không được để trống", AuthValidators.validateLoginPassword(""))
}

/** Đăng ký: mật khẩu, nhập lại mật khẩu và thanh độ mạnh. */
class DangKyTestCase {
    private fun pass(s: String) = AuthValidators.validatePassword(s)

    /** TC | DK7 | Sai | Mật khẩu: 12345678 (chỉ có số) | "…cả chữ và số" */
    @Test fun DK7_mat_khau_chi_co_so() = assertEquals("Mật khẩu phải bao gồm cả chữ và số", pass("12345678"))

    /** TC | DK8 | Trống | Mật khẩu trống | "Mật khẩu không được để trống" */
    @Test fun DK8_mat_khau_trong() = assertEquals("Mật khẩu không được để trống", pass(""))

    /** TC | DK9 | Đúng | Mật khẩu: lokap2026 | Hợp lệ */
    @Test fun DK9_mat_khau_hop_le() = assertNull(pass("lokap2026"))

    /** TC | DK10 | Đúng | Mật khẩu có dấu: mậtkhẩu12 | Hợp lệ (chữ tiếng Việt vẫn là chữ) */
    @Test fun DK10_mat_khau_co_dau_tieng_viet() = assertNull(pass("mậtkhẩu12"))

    /** TC | DK11 | Trống | Ô Nhập lại mật khẩu trống | "Vui lòng nhập lại mật khẩu" */
    @Test fun DK11_nhap_lai_trong() =
        assertEquals("Vui lòng nhập lại mật khẩu", AuthValidators.validateConfirmPassword("lokap2026", ""))

    /** TC | DK12 | Đúng | Nhập lại trùng mật khẩu | Hợp lệ */
    @Test fun DK12_nhap_lai_khop() = assertNull(AuthValidators.validateConfirmPassword("lokap2026", "lokap2026"))

    /** TC | DK13 | Sai | Nhập lại khác chữ hoa: Lokap2026 / lokap2026 | "…nhập lại không khớp" */
    @Test fun DK13_nhap_lai_khac_chu_hoa() =
        assertEquals("Mật khẩu nhập lại không khớp", AuthValidators.validateConfirmPassword("Lokap2026", "lokap2026"))

    /** TC | DK14 | Trống | Chưa gõ mật khẩu | Thanh độ mạnh ẩn (NONE) */
    @Test fun DK14_do_manh_khi_trong() = assertEquals(PasswordStrength.NONE, AuthValidators.calculatePasswordStrength(""))

    /** TC | DK15 | Biên | Mật khẩu: abcdefgh (8 chữ) | Độ mạnh: yếu */
    @Test fun DK15_do_manh_yeu() = assertEquals(PasswordStrength.WEAK, AuthValidators.calculatePasswordStrength("abcdefgh"))

    /** TC | DK16 | Đúng | Mật khẩu: Lokap@2026x | Độ mạnh: mạnh */
    @Test fun DK16_do_manh_manh() = assertEquals(PasswordStrength.STRONG, AuthValidators.calculatePasswordStrength("Lokap@2026x"))

    /** TC | DK17 | Biên | Mật khẩu: lokap20261 (10 ký tự) | Độ mạnh: vừa */
    @Test fun DK17_do_manh_vua() = assertEquals(PasswordStrength.MEDIUM, AuthValidators.calculatePasswordStrength("lokap20261"))

    /** TC | DK18 | Biên | Mật khẩu: 1234567 (7 số) | Báo độ dài trước: "…ít nhất 8 ký tự" */
    @Test fun DK18_bao_do_dai_truoc() = assertEquals("Mật khẩu phải có ít nhất 8 ký tự", pass("1234567"))
}

/** Hồ sơ: tên hiển thị, username, năm sinh, giới thiệu. */
class HoSoTestCase {
    private val thisYear = LocalDate.now().year
    private fun name(s: String) = AuthValidators.validateDisplayName(s)
    private fun user(s: String) = AuthValidators.validateUsernameFormat(s)

    /** TC | HS3 | Trống | Tên hiển thị chỉ có dấu cách | "Tên hiển thị không được để trống" */
    @Test fun HS3_ten_chi_co_dau_cach() = assertEquals("Tên hiển thị không được để trống", name("   "))

    /** TC | HS4 | Biên | Tên hiển thị: A (1 ký tự) | "…cần ít nhất 2 ký tự" */
    @Test fun HS4_ten_mot_ky_tu() = assertEquals("Tên hiển thị cần ít nhất 2 ký tự", name("A"))

    /** TC | HS5 | Biên | Tên hiển thị 30 ký tự | Hợp lệ */
    @Test fun HS5_ten_30_ky_tu() = assertNull(name("a".repeat(30)))

    /** TC | HS6 | Biên | Tên hiển thị 31 ký tự | "Tên hiển thị tối đa 30 ký tự" */
    @Test fun HS6_ten_31_ky_tu() = assertEquals("Tên hiển thị tối đa 30 ký tự", name("a".repeat(31)))

    /** TC | HS7 | Đúng | Tên: Nguyễn Văn An | Hợp lệ */
    @Test fun HS7_ten_tieng_viet() = assertNull(name("Nguyễn Văn An"))

    /** TC | HS8 | Trống | Username trống | "Username không được để trống" */
    @Test fun HS8_username_trong() = assertEquals("Username không được để trống", user(""))

    /** TC | HS9 | Sai | Username: Lokap (chữ hoa) | "Chỉ dùng chữ thường…" */
    @Test fun HS9_username_chu_hoa() = assertTrue(user("Lokap")!!.startsWith(USERNAME_SAI))

    /** TC | HS10 | Sai | Username: lộc (có dấu) | "Chỉ dùng chữ thường…" */
    @Test fun HS10_username_co_dau() = assertTrue(user("lộc")!!.startsWith(USERNAME_SAI))

    /** TC | HS11 | Sai | Username: an-le (gạch ngang) | "Chỉ dùng chữ thường…" */
    @Test fun HS11_username_gach_ngang() = assertTrue(user("an-le")!!.startsWith(USERNAME_SAI))

    /** TC | HS12 | Biên | Username: abc (3 ký tự) | Hợp lệ */
    @Test fun HS12_username_3_ky_tu() = assertNull(user("abc"))

    /** TC | HS13 | Biên | Năm sinh: vừa đủ 13 tuổi | Hợp lệ */
    @Test fun HS13_vua_du_13_tuoi() = assertNull(AuthValidators.validateBirthYear(thisYear - 13))

    /** TC | HS14 | Biên | Năm sinh: 1919 | "Năm sinh không hợp lệ" */
    @Test fun HS14_nam_sinh_1919() = assertEquals("Năm sinh không hợp lệ", AuthValidators.validateBirthYear(1919))

    /** TC | HS15 | Sai | Năm sinh: năm sau | "Năm sinh không hợp lệ" */
    @Test fun HS15_nam_sinh_tuong_lai() = assertEquals("Năm sinh không hợp lệ", AuthValidators.validateBirthYear(thisYear + 1))

    /** TC | HS16 | Biên | Giới thiệu 60 ký tự | Hợp lệ */
    @Test fun HS16_gioi_thieu_60_ky_tu() = assertNull(AuthValidators.validateBio("a".repeat(60)))

    /** TC | HS17 | Biên | Giới thiệu 61 ký tự | "Giới thiệu tối đa 60 ký tự" */
    @Test fun HS17_gioi_thieu_61_ky_tu() =
        assertEquals("Giới thiệu tối đa 60 ký tự", AuthValidators.validateBio("a".repeat(61)))
}

/** Cài đặt: số điện thoại khôi phục và email liên kết. */
class CaiDatTestCase {
    private fun phone(s: String) = SettingsValidators.validateRecoveryPhone(s)

    /** TC | CD7 | Đúng | SĐT: 0912345678 | Hợp lệ */
    @Test fun CD7_sdt_10_so() = assertNull(phone("0912345678"))

    /** TC | CD8 | Đúng | SĐT có dấu cách: 0912 345 678 | Hợp lệ */
    @Test fun CD8_sdt_co_dau_cach() = assertNull(phone("0912 345 678"))

    /** TC | CD9 | Đúng | SĐT quốc tế: +84 912 345 678 | Hợp lệ */
    @Test fun CD9_sdt_quoc_te() = assertNull(phone("+84 912 345 678"))

    /** TC | CD10 | Trống | SĐT trống | "Vui lòng nhập số điện thoại" */
    @Test fun CD10_sdt_trong() = assertEquals("Vui lòng nhập số điện thoại", phone(""))

    /** TC | CD11 | Biên | SĐT 9 số: 091234567 | "Số điện thoại không hợp lệ" */
    @Test fun CD11_sdt_9_so() = assertTrue(phone("091234567")!!.startsWith(SDT_SAI))

    /** TC | CD12 | Biên | SĐT 12 số: 091234567890 | "Số điện thoại không hợp lệ" */
    @Test fun CD12_sdt_12_so() = assertTrue(phone("091234567890")!!.startsWith(SDT_SAI))

    /** TC | CD13 | Sai | SĐT: +0912345678 | "Số điện thoại không hợp lệ" */
    @Test fun CD13_sdt_ma_quoc_gia_so_0() = assertTrue(phone("+0912345678")!!.startsWith(SDT_SAI))

    /** TC | CD14 | Sai | SĐT thiếu ngoặc: (84 912345678 | "Định dạng số điện thoại không hợp lệ" */
    @Test fun CD14_sdt_thieu_ngoac() = assertEquals("Định dạng số điện thoại không hợp lệ", phone("(84 912345678"))

    /** TC | CD15 | Đúng | SĐT bàn: (024) 3825 1234 | Hợp lệ */
    @Test fun CD15_sdt_ban_co_ngoac() = assertNull(phone("(024) 3825 1234"))

    /** TC | CD16 | Sai | SĐT lẫn chữ: 0912abc678 | "…chỉ được chứa chữ số…" */
    @Test fun CD16_sdt_lan_chu() =
        assertEquals("Số điện thoại chỉ được chứa chữ số và mã quốc gia", phone("0912abc678"))

    /** TC | CD17 | Đúng | Lưu SĐT: 0912-345.678 | Lưu thành 0912345678 */
    @Test fun CD17_chuan_hoa_sdt() = assertEquals("0912345678", SettingsValidators.normalizeRecoveryPhone("0912-345.678"))

    /** TC | CD18 | Sai | Email liên kết: lokap.vn | "Email sai định dạng" */
    @Test fun CD18_email_lien_ket_thieu_a_cong() = assertEquals(EMAIL_SAI, SettingsValidators.validateLinkedEmail("lokap.vn"))
}

/** Kết bạn: link mời và mã QR `lokap://add/<username>`. */
class KetBanTestCase {
    /** TC | KB2 | Đúng | Tạo link cho @An.Le | lokap://add/an.le */
    @Test fun KB2_tao_link_moi() = assertEquals("lokap://add/an.le", FriendCode.linkFor("@An.Le"))

    /** TC | KB3 | Đúng | Quét QR lokap://add/an.le | Ra username an.le */
    @Test fun KB3_doc_ma_qr() = assertEquals("an.le", FriendCode.parse("lokap://add/an.le"))

    /** TC | KB4 | Đúng | Link viết hoa LOKAP://ADD/An.Le | Ra username an.le */
    @Test fun KB4_link_viet_hoa() = assertEquals("an.le", FriendCode.parse("LOKAP://ADD/An.Le"))

    /** TC | KB5 | Đúng | Link có ?ref=qr ở cuối | Bỏ phần sau ?, ra an.le */
    @Test fun KB5_link_co_tham_so() = assertEquals("an.le", FriendCode.parse("lokap://add/an.le?ref=qr"))

    /** TC | KB6 | Đúng | Nhập @an_le | Ra username an_le */
    @Test fun KB6_nhap_a_cong_username() = assertEquals("an_le", FriendCode.parse("@an_le"))

    /** TC | KB7 | Sai | QR là link web https://lokap.vn/add/an.le | Không nhận (null) */
    @Test fun KB7_qr_link_web() = assertNull(FriendCode.parse("https://lokap.vn/add/an.le"))

    /** TC | KB8 | Biên | QR lokap://add/ab (2 ký tự) | Không nhận (null) */
    @Test fun KB8_username_2_ky_tu() = assertNull(FriendCode.parse("lokap://add/ab"))

    /** TC | KB9 | Biên | Link có dấu / ở cuối | Vẫn ra an.le */
    @Test fun KB9_link_dau_gach_cuoi() = assertEquals("an.le", FriendCode.parse("lokap://add/an.le/"))
}

/** Thời gian hiện dưới ảnh ("5 phút trước"…). */
class ThoiGianTestCase {
    private val now = Instant.parse("2026-11-29T08:00:00Z")
    private fun ago(d: Duration, delayed: Boolean = false) = formatTimeAgo(now.minus(d), now, delayed)

    /** TC | TG1 | Biên | Ảnh chụp 59 giây trước | "vừa xong" */
    @Test fun TG1_59_giay() = assertEquals("vừa xong", ago(Duration.ofSeconds(59)))

    /** TC | TG2 | Biên | Ảnh chụp 60 giây trước | "1 phút trước" */
    @Test fun TG2_60_giay() = assertEquals("1 phút trước", ago(Duration.ofSeconds(60)))

    /** TC | TG3 | Biên | Ảnh chụp 23 giờ 59 phút trước | "23 giờ trước" */
    @Test fun TG3_23_gio_59_phut() = assertEquals("23 giờ trước", ago(Duration.ofMinutes(23 * 60 + 59)))

    /** TC | TG4 | Đúng | Ảnh hẹn giờ, chụp 3 ngày trước | "chụp 3 ngày trước" */
    @Test fun TG4_anh_hen_gio_3_ngay() = assertEquals("chụp 3 ngày trước", ago(Duration.ofDays(3), delayed = true))

    /** TC | TG5 | Đúng | Ảnh chụp 45 ngày trước | "1 tháng trước" */
    @Test fun TG5_45_ngay() = assertEquals("1 tháng trước", ago(Duration.ofDays(45)))

    /** TC | TG6 | Sai | Giờ máy chạy nhanh 5 phút (ảnh ở tương lai) | "vừa xong", không ra số âm */
    @Test fun TG6_gio_tuong_lai() = assertEquals("vừa xong", formatTimeAgo(now.plusSeconds(300), now))
}

/** Ảnh: chế độ Tiết kiệm dữ liệu (ảnh 640 px). */
class AnhTestCase {
    private val goc = "https://res.cloudinary.com/demo/image/upload/v123/lokap/posts/a/x.jpg"
    private fun saver(url: String, on: Boolean = true) = CloudinaryImagePolicy.dataSaverUrl(url, on)

    /** TC | AN1 | Đúng | Bật Tiết kiệm, ảnh Cloudinary .jpg | Thêm w_640,h_640 vào link */
    @Test fun AN1_bat_tiet_kiem() = assertEquals(
        "https://res.cloudinary.com/demo/image/upload/q_auto:eco,f_auto,c_limit,w_640,h_640/v123/lokap/posts/a/x.jpg",
        saver(goc)
    )

    /** TC | AN2 | Đúng | Tắt Tiết kiệm | Giữ link gốc */
    @Test fun AN2_tat_tiet_kiem() = assertEquals(goc, saver(goc, on = false))

    /** TC | AN3 | Sai | Link http:// (không https) | Giữ nguyên */
    @Test fun AN3_link_http() = goc.replace("https", "http").let { assertEquals(it, saver(it)) }

    /** TC | AN4 | Sai | Ảnh không thuộc Cloudinary | Giữ nguyên */
    @Test fun AN4_link_trang_khac() =
        "https://example.com/demo/image/upload/v1/x.jpg".let { assertEquals(it, saver(it)) }

    /** TC | AN5 | Biên | Link đã có cỡ w_200 | Giữ nguyên, không chồng 2 cỡ */
    @Test fun AN5_link_da_co_co_anh() =
        "https://res.cloudinary.com/demo/image/upload/w_200/v1/x.jpg".let { assertEquals(it, saver(it)) }

    /** TC | AN6 | Biên | Gọi Tiết kiệm 2 lần cho cùng ảnh | Chỉ thêm 1 lần */
    @Test fun AN6_goi_hai_lan() = assertEquals(saver(goc), saver(saver(goc)))

    /** TC | AN7 | Sai | Link video .mp4 | Giữ nguyên */
    @Test fun AN7_link_video() =
        "https://res.cloudinary.com/demo/video/upload/v1/a/x.mp4".let { assertEquals(it, saver(it)) }

    /** TC | AN8 | Sai | Link có ?token=abc | Giữ nguyên, không làm hỏng token */
    @Test fun AN8_link_co_token() = "$goc?token=abc".let { assertEquals(it, saver(it)) }
}

/** Giao diện: độ tương phản và bố cục theo cỡ màn hình. */
class GiaoDienTestCase {
    /** TC | GD2 | Đúng | Chữ đen trên nền trắng | Tương phản 21:1 */
    @Test fun GD2_tuong_phan_den_trang() = assertEquals(21f, contrastRatio(Color.Black, Color.White), 0.1f)

    /** TC | GD3 | Giao diện | Màu chat #EEEEEE trên nền trắng | Đổi sang màu dự phòng dễ đọc */
    @Test fun GD3_mau_qua_nhat_doi_mau() =
        assertEquals(Color.Black, Color(0xFFEEEEEE).readableOn(Color.White, fallback = Color.Black))

    /** TC | GD4 | Biên | Màn rộng 599 dp | Bố cục điện thoại (Compact) */
    @Test fun GD4_man_599dp() = assertEquals(WidthClass.COMPACT, widthClassOf(599f))

    /** TC | GD5 | Biên | Màn rộng 600 dp | Bố cục máy tính bảng (Medium) */
    @Test fun GD5_man_600dp() = assertEquals(WidthClass.MEDIUM, widthClassOf(600f))

    /** TC | GD6 | Giao diện | Điện thoại xoay ngang 800×400 dp | Thanh điều hướng chuyển sang cạnh trái */
    @Test fun GD6_xoay_ngang() = WindowClass(800f, 400f).let { assertTrue(it.useRail && it.isShort) }

    /** TC | GD7 | Biên | Màn hẹp 359 dp | Chế độ máy hẹp, vẫn dùng thanh dưới */
    @Test fun GD7_man_hep_359dp() = WindowClass(359f, 800f).let { assertTrue(it.isNarrow); assertFalse(it.useRail) }

    /** TC | GD8 | Biên | Lưới ảnh rộng 300 dp | Tối thiểu 3 cột */
    @Test fun GD8_luoi_anh_toi_thieu_3_cot() = assertEquals(3, photoGridColumns(300f))
}

/** Đăng lại và nhắn tin kèm ảnh. */
class DangLaiNhanTinTestCase {
    private val now = Instant.parse("2026-11-29T08:00:00Z")
    private val me = User("u_toi", "toi", "Tôi", null)
    private val other = User("u_ban", "ban", "Bạn", null)
    private val anhCongKhai = SampleData.posts.first().copy(
        author = other, audience = Audience.PUBLIC, sendState = PostSendState.SENT, publicVisibleAt = null
    )

    /** TC | DL2 | Đúng | Ảnh công khai của người khác | Bấm Đăng lại được */
    @Test fun DL2_dang_lai_anh_cong_khai() = assertTrue(canRepost(anhCongKhai, me.id, now))

    /** TC | DL3 | Sai | Ảnh của chính mình | Không đăng lại được */
    @Test fun DL3_anh_cua_minh() = assertFalse(canRepost(anhCongKhai.copy(author = me), me.id, now))

    /** TC | DL4 | Sai | Ảnh chỉ gửi bạn bè | Không đăng lại được */
    @Test fun DL4_anh_ban_be() = assertFalse(canRepost(anhCongKhai.copy(audience = Audience.FRIENDS), me.id, now))

    /** TC | DL5 | Biên | Ảnh hẹn giờ, còn 1 phút nữa mới hiện | Chưa đăng lại được */
    @Test fun DL5_anh_chua_toi_gio() =
        assertFalse(canRepost(anhCongKhai.copy(publicVisibleAt = now.plusSeconds(60)), me.id, now))

    /** TC | DL6 | Sai | Chưa đăng nhập | Không đăng lại được */
    @Test fun DL6_chua_dang_nhap() = assertFalse(canRepost(anhCongKhai, "", now))

    /** TC | NT1 | Đúng | Ảnh của bạn bè | Hiện thanh "Gửi tin nhắn…" */
    @Test fun NT1_nhan_tin_anh_ban_be() = assertTrue(canMessageAbout(anhCongKhai, me.id, FriendStatus.FRIENDS))

    /** TC | NT2 | Sai | Ảnh của người lạ | Ẩn thanh "Gửi tin nhắn…" */
    @Test fun NT2_nhan_tin_anh_nguoi_la() = assertFalse(canMessageAbout(anhCongKhai, me.id, FriendStatus.NONE))
}

/** Lỗi mạng và câu báo lỗi cho người dùng. */
class LoiMangTestCase {
    /** TC | LM1 | Mất mạng | Lỗi IOException khi gọi server | Nhận ra là mất mạng */
    @Test fun LM1_ioexception_la_mat_mang() = assertTrue(IOException("timeout").isNetworkError())

    /** TC | LM2 | Mất mạng | Lỗi mạng bị bọc trong lỗi khác | Vẫn nhận ra là mất mạng */
    @Test fun LM2_loi_mang_bi_boc() = assertTrue(RuntimeException("wrap", IOException("reset")).isNetworkError())

    /** TC | LM3 | Mất mạng | Đổi lỗi mạng sang câu cho người dùng | "Mất kết nối mạng…" (OFFLINE) */
    @Test fun LM3_cau_bao_mat_mang() {
        val e = IOException("no route").toAppException()
        assertEquals("Mất kết nối mạng. Kiểm tra mạng rồi thử lại.", e.message)
        assertEquals(AppException.Reason.OFFLINE, e.reason)
    }

    /** TC | LM4 | Sai | Cloudinary từ chối ảnh (lỗi không tạm thời) | Không tự gửi lại */
    @Test fun LM4_loi_anh_khong_thu_lai() = assertFalse(CloudinaryException("Ảnh quá lớn", retryable = false).isRetryable())
}
