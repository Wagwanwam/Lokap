# Lokap 1.0.3 · Kiểm thử ngày 16/12/2026

Trong 56 phát hiện đã kiểm tra lại lúc 04:30 (UTC+7), **54 mục không tái hiện và 2 mục còn tái hiện một phần**. Có thêm một lỗi ở album chung, tính riêng vì nằm ngoài danh sách ban đầu.

| Ưu tiên | Không tái hiện | Còn một phần | Chưa xác minh | Tổng |
| --- | ---: | ---: | ---: | ---: |
| P1 | 7 | 1 | 0 | 8 |
| P2 | 34 | 1 | 0 | 35 |
| P3 | 13 | 0 | 0 | 13 |
| **Tổng** | **54** | **2** | **0** | **56** |

Lượt 04:30 dùng Pixel 10 Pro và Pixel 10 Pro XL (API 37) với bản release, gói QA, dữ liệu mẫu, kiểm thử JVM và Firestore Emulator. Kết quả chỉ áp dụng cho điều kiện đã kiểm tra. Nhóm chưa xác nhận việc nhận thông báo đẩy trên máy thật, bản đồ trực tuyến hoặc TalkBack trong lượt này.

## Các tình huống cần kiểm tra tiếp

| Tình huống | Cách tái hiện và kết quả | Điều kiện đạt |
| --- | --- | --- |
| Album chung, ngoài 56 mục | Mở trang cuối của album hai chặng ở chế độ sách. Đổi vai trò chủ biên thành người góp hoặc bỏ một chặng để giảm từ bốn trang xuống ba. Với dữ liệu mẫu, ba lần thử ghi nhận `IndexOutOfBoundsException` trong `AlbumBook.kt`. | Trang đang xem luôn nằm trong phạm vi hợp lệ khi số trang thay đổi. Cần xác minh với hai máy thật. |
| LK-03 · P1 | Từ màn đăng ký, mở liên kết điều khoản trước khi chọn đồng ý. Người dùng đọc được chính sách bảo mật, vẫn thiếu điều khoản sử dụng. | Đọc được cả hai nội dung trước khi chấp thuận. |
| LK-52 · P2 | Mở tìm kiếm ở chiều rộng khoảng 361 dp, cỡ chữ 160%. Đã có số người tìm thấy, nhưng cuối dòng gợi ý bị cắt. | Hiển thị đủ gợi ý ở cỡ chữ 100% và 160%. |

## Kiểm tra trước bàn giao

APK đã ký có mã phiên bản 3. SHA-256 của tệp cài trên Samsung khớp với bản release trong lượt 04:30.

```text
4f9a0315324498e9b99886c55fbccbf3dbe55f5996a6358ce06c080999dc7b3f
```

| Bộ kiểm thử | Kết quả | Môi trường |
| --- | ---: | --- |
| Android JVM | 1.116/1.116 | `./gradlew :app:testDebugUnitTest` |
| Firestore Rules | 336/336 | Firestore Emulator, dự án cục bộ `demo-lokap` |
| Dịch vụ máy chủ | 123/123 | `npm --prefix firebase/functions test` |
| Giao diện bản release | 18/18 | Samsung SM-S901E sau khi mở khóa |
| Giao diện bản release | 18/18 | Pixel 10 Pro tạm thời, tắt mạng |

Đã cài đè giữ dữ liệu trên Samsung. Lần mở lạnh đầu tiên mất 583 ms theo Android Activity Manager. Đây là một lần đo. Khi máy khóa, 17 ca không truy cập được cây giao diện. Lượt chạy đầy đủ sau khi mở khóa đã đạt cả 18 ca.

Hai thiết bị chạy cùng bộ kiểm thử giao diện tạm thời với dữ liệu mẫu. Các ca bao gồm chọn người nhận và hẹn giờ, mở ảnh riêng trong chat, kéo làm mới bảng tin, trạng thái hồ sơ, nhãn riêng tư, ảnh bìa, mã mời, quyền thành viên, lịch chuyến đi và loại tọa độ khỏi ảnh xem trước. Bài thử ảnh riêng tìm theo tên tác giả, kiểm tra chú thích chỉ hiện một lần và xác nhận đúng mã bài khi chạm ảnh.

Các bộ kiểm thử có phạm vi giao nhau với 56 phát hiện. Không cộng số ca vào số phát hiện. Đợt này chỉ kiểm thử luật trên trình giả lập. Xem [kết quả nâng cấp 1.0.4](lokap-1.0.4.md) để đối chiếu với luật đang chạy trên máy chủ.
