# Lokap 1.0.4 · Nâng cấp và kiểm thử ngày 16/12/2026

Samsung SM-S901E đã cập nhật tại chỗ từ 1.0.3 (mã 3) lên **1.0.4 (mã 4)**. Ứng dụng mở được sau khi cài và giữ dữ liệu cũ. Mã SHA-256 của APK đọc trên thiết bị khớp với tệp release đã ký.

```text
5a7c0bca1888c3814efd087eb4887954f9dcdd433cc12b4b3bb136d778370df4
```

## Kết quả trên bản 1.0.4

| Bộ kiểm thử | Đạt | Phạm vi |
| --- | ---: | --- |
| Android JVM | 1.116/1.116 | Logic ứng dụng, gồm các ca hồi quy |
| Firestore Emulator | 336/336 | Luật trong PR, dự án cục bộ demo-lokap |
| Dịch vụ máy chủ | 123/123 | Kiểm thử mã xử lý yêu cầu và thông báo |
| Samsung SM-S901E | 18/18 | Bản release, dữ liệu mẫu, màn hình mở khóa |
| Pixel 10 Pro | 18/18 | Cùng bản release trên máy ảo tạm đã ngắt mạng |

Lượt đầu trên Samsung bị gián đoạn khi máy khóa, khiến 11 ca không truy cập được giao diện Compose. Sau khi mở khóa, cả 18 ca đều đạt. Bộ thử tạm kiểm tra người nhận, hẹn giờ, ảnh riêng trong chat, bảng tin, hồ sơ, album, lịch chuyến đi và quyền thành viên. Đã gỡ gói thử khỏi Samsung.

Trình giả lập Firestore vẫn ghi nhận một số thao tác bị từ chối khi chạm giới hạn 1.000 biểu thức. Hiện tượng này cũng có ở lượt 1.0.3. Khi rà soát luật, cần kiểm tra nguyên nhân từ chối ở các ca này.

## Phạm vi thay đổi

Bản này cập nhật thông tin phiên bản và cách tạo thông tin tải xuống. Mã chức năng Android và luật Firestore giữ nguyên so với commit `0f13fdc`. Lượt [kiểm tra lại 56 phát hiện](lokap-1.0.3.md) lúc 04:30 dùng bản 1.0.3. Nhóm chưa chạy lại toàn bộ 56 mục trên 1.0.4. LK-03, LK-52 và lỗi album giảm số trang vẫn cần xử lý.

Bản cục bộ mặc định dùng mã 4. Khi GitHub Actions chạy, mã cài đặt theo số lượt build để Android nhận diện cập nhật. Bản release lấy tên 1.0.4 từ Gradle, còn kênh debug giữ cách đánh số theo lượt build. Tệp `version.json` lấy tên và mã từ thông tin đầu ra của APK.

## Trạng thái triển khai

Đợt này chỉ cài APK trực tiếp và kiểm thử. Chưa phát hành APK mới qua GitHub Releases hoặc triển khai dịch vụ, chỉ mục hay luật Firestore.

Đối chiếu ngày 16/12 cho thấy máy chủ đã có luật cho mục Đã lưu. Điểm khác về logic giữa luật đang chạy và PR là giới hạn tiểu sử. Máy chủ cho phép 60 đơn vị UTF-16, còn PR cho phép 120 để chứa tối đa 60 ký tự có thể gồm emoji. Ứng dụng vẫn giới hạn 60 điểm mã Unicode. Cần rà soát và triển khai phần luật này riêng nếu muốn máy chủ chấp nhận các tiểu sử dài hơn 60 đơn vị UTF-16.
