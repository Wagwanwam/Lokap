# Nghiệm thu Chuyến đi 2a trên điện thoại

Ngày lập 15/12/2026. Chưa chạy. Chỉ dùng tài khoản thử và ảnh giả được phép. Không ghi token QR, digest, URL đầy đủ hay thông tin đăng nhập vào bằng chứng.

## Trước khi chạy

- Ghi mã bản dựng, SHA của APK, ngày giờ, thiết bị, Android, múi giờ và phiên bản rules, chỉ mục, relay của môi trường thử. Mỗi ca khởi tạo album mới. Không thử ghi vào dự án thật.
- An là chủ, Bình góp ảnh, Chi làm chủ biên, Dũng đứng ngoài rồi vào muộn. Dùng ít nhất hai máy, tách tài khoản và đối chiếu máy chủ. Chuẩn bị ảnh giả có GPS, ảnh không GPS, ảnh trùng nội dung khác mã và ba chặng. Dùng hai múi giờ khác nhau.
- Chạy `adb devices`. Máy thật phải ở trạng thái device. Nếu thiếu, kiểm tra cáp, USB debugging và hộp thoại cho phép gỡ lỗi USB. Trước mỗi lệnh `adb shell input`, kiểm tra `adb shell dumpsys window | Select-String mCurrentFocus` đúng vn.nhom2.lokap. Hỏi chủ máy trước khi chạy connectedDebugAndroidTest vì có thể gỡ ứng dụng và mất dữ liệu.
- Dữ liệu chặng, lời mời và ảnh cần môi trường thử đã có cấu hình tương ứng. RelayClient tắt khi dùng Firebase Emulator. Trong trường hợp đó chỉ kiểm tra nhánh từ chối tải, dùng dữ liệu giả để kiểm quyền. Ghi riêng ca không có điều kiện chạy.

| Bản dựng và SHA | Ngày | Máy và Android | Tài khoản, múi giờ | Môi trường thử |
|---|---|---|---|---|
| | | | | |
| | | | | |

## Ca thử

| Ca | Thao tác | Kết quả mong đợi | Thực tế | Bằng chứng |
|---|---|---|---|---|
| D01.1 | An vào Hồ sơ → Chuyến đi, tạo album ba ngày, thêm ba chặng, đổi thứ tự. Thử ngày sai và thu hẹp ngày ngoài chặng. | Lưu đúng ngày, múi giờ và thứ tự. UI chặn khoảng ngày sai. Một chủ, một lần vào và một chỉ mục. | | |
| D01.2 | An mời đích danh Bình. Chi dùng cùng mã. Bình xin vào, An từ chối. Thử gửi lại cùng mã. | Chỉ Bình thấy lời mời. Chưa thấy nội dung nhóm. Không tự mở lại yêu cầu đã từ chối. | | |
| D01.3 | Dũng quét QR hai lần khi chờ. Thử mở album, ảnh, chặng, thành viên, trang qua đường dẫn và truy vấn. Thu hồi trước khi duyệt. | Chỉ một yêu cầu. Các đường đọc bị từ chối. Không thể duyệt bằng mã thu hồi. | | |
| D01.4 | Chuẩn bị mã thử trước và sau 24 giờ theo đồng hồ máy chủ. Thử hết hạn khi chờ. Đổi giờ điện thoại và thử lại. | Máy chủ từ chối xin hoặc duyệt khi đến hạn dù giờ máy thay đổi. | | |
| D01.5 | An duyệt Bình và Chi từ mã mới, đổi vai trò Chi. Chi thử duyệt Dũng, đổi vai trò và sửa chặng. An duyệt Dũng, quét lại, thu hồi mã. | Chỉ An duyệt và đổi vai trò. Chi sửa được chặng. Không đổi approvedAt hoặc tạo hai lần vào. Thu hồi mã không xoá người đã vào. | | |
| D02.1 | Bình và Chi gửi ảnh trước khi Dũng vào. Sau đó gửi ảnh có ngày chụp cũ. Dũng mở lại, xem thêm và kiểm đếm. | Chỉ ảnh gửi từ mốc vào hoặc đã cấp quyền hiện ra. Không lộ địa điểm cũ, tổng ẩn, bìa hay thông báo. | | |
| D02.2 | An xin ảnh cũ của Bình theo chặng cho Dũng. Chi thử đọc yêu cầu. Bình cấp một ảnh và đóng yêu cầu. An thử cấp thay Chi. | Chỉ Bình đọc và đóng yêu cầu. Chưa cấp thì Dũng không thấy ảnh. Sau khi cấp chỉ thêm một ảnh, không thêm ảnh cùng chặng. | | |
| D02.3 | Đang mở ảnh thì Bình rút quyền, thử chặn cả hai chiều riêng rẽ. Thử rút ảnh. Quay lại màn hoặc mở lại app. | Ảnh và số đếm cập nhật khi nhận thay đổi. Không còn bản cũ mở được trong app. Ghi riêng rủi ro URL bên ngoài. | | |
| D02.4 | Xoá Dũng rồi mời lại bằng mã mới. Thử lại mã, grant và đường dẫn của lần trước. | Mã cũ bị chặn. Lần vào mới có mốc mới và cần tác giả cấp lại. | | |
| Góp ảnh | Chụp, chọn nhiều ảnh, chỉnh ngày và thứ tự, thử quay ngang và từ chối camera. Gửi qua màn soạn và kiểm gửi riêng, địa danh. | Chỉ gửi sau khi chọn album và chặng, xác nhận số người. Hai chế độ loại trừ ẩn nút. Kiểm tra đúng tác giả và không có bản ghi posts, TimeMap. | | |
| GPS và ký | Chạy TripPreviewTest, kiểm EXIF JPEG đã tải trong môi trường thử. Thử relay thiếu cấu hình và từ chối 403. | Bản gốc giữ GPS. Bản nhóm không có GPS. Nếu ký lỗi không chuyển sang Unsigned, không báo thành công giả. | | |
| D04 phần rules | Bình chọn giữ một trong hai ảnh. An xoá Bình khi đang góp. Thử lại ghi ảnh, chặng, grant, phiếu. Kiểm tra từ Chi. | Bình mất quyền, chỉ ảnh đã chọn giữ còn hiện. Không có quyền giả danh người khác hoặc tái dùng mã ảnh đã rút. | | |

Dừng ca nếu lộ ảnh, sai UID hoặc ghi nhầm nơi. Lưu bằng chứng đã che thông tin, giữ bản gốc thử và đối chiếu dữ liệu trước khi chạy lại. Chưa nghiệm thu hàng đợi, đổi phiên với ảnh chờ hoặc các luồng 2c. Các ca P0 của cả Chuyến đi phải đạt trước khi dùng dữ liệu thật.
