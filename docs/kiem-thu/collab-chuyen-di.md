# Nghiệm thu Chuyến đi 2a và 2b trên điện thoại

Ngày lập 15/12/2026. Chưa chạy. Chỉ dùng tài khoản thử và ảnh giả được phép. Không ghi token QR, digest, URL đầy đủ hay thông tin đăng nhập vào bằng chứng.

## Trước khi chạy

- Ghi mã bản dựng, SHA của APK, ngày giờ, thiết bị, Android, múi giờ và phiên bản rules, chỉ mục, relay của môi trường thử. Mỗi ca khởi tạo album mới. Không thử ghi vào dự án thật.
- An là chủ, Bình góp ảnh, Chi làm chủ biên, Dũng đứng ngoài rồi vào muộn. Dùng ba máy cho D03, ít nhất hai máy cho các ca còn lại, tách tài khoản và đối chiếu máy chủ. Chuẩn bị ảnh giả có GPS, ảnh không GPS, ảnh trùng nội dung khác mã và ba chặng. Dùng hai múi giờ khác nhau.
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
| D01.2 | An mời đích danh Bình. Chi dùng cùng mã. Bình đồng ý, thử lại cùng mã. | Chỉ Bình thấy lời mời và tên An. Trước khi đồng ý chưa thấy nhóm. Khi đồng ý vào ngay với vai trò người góp, chỉ một lần vào. | | |
| D01.3 | Dũng (chưa vào nhóm) thử mở album, ảnh, chặng, thành viên qua đường dẫn. An tạo mã QR. Dũng quét hai lần rồi bấm Tham gia. An thu hồi mã, người khác quét. | Trước khi vào, các đường đọc bị từ chối. Bấm Tham gia là vào ngay với vai trò người góp, chỉ một lần vào. Mã thu hồi báo hết hiệu lực. | | |
| D01.4 | Tạo mã với từng hạn 24 giờ, 7 ngày, hết chuyến. Dùng mã trước và sau hạn. Đổi giờ điện thoại và thử lại. | Hạn hiện đúng ở màn QR và danh sách lời mời. Máy chủ từ chối khi quá hạn dù giờ máy thay đổi. | | |
| D01.5 | An đổi vai trò Chi giữa Chủ biên và Người góp. Chi thử đổi vai trò người khác và sửa chặng. | Chỉ có hai vai trò để chọn. Chỉ An đổi được. Chi là chủ biên thì sửa được chặng. Thu hồi mã không xoá người đã vào. | | |
| D02.1 | Bình và Chi gửi ảnh trước khi Dũng vào. Sau đó gửi ảnh có ngày chụp cũ. Dũng mở lại, xem thêm và kiểm đếm. | Chỉ ảnh gửi từ mốc vào hoặc đã cấp quyền hiện ra. Không lộ địa điểm cũ, tổng ẩn, bìa hay thông báo. | | |
| D02.2 | An xin ảnh cũ của Bình theo chặng cho Dũng. Chi thử đọc yêu cầu. Bình cấp một ảnh và đóng yêu cầu. An thử cấp thay Chi. | An thấy trạng thái đang chờ, chỉ Bình đóng yêu cầu. Chưa cấp thì Dũng không thấy ảnh. Sau khi cấp chỉ thêm một ảnh, không thêm ảnh cùng chặng. | | |
| D02.3 | Đang mở ảnh thì Bình rút quyền, thử chặn cả hai chiều riêng rẽ. Thử rút ảnh. Quay lại màn hoặc mở lại app. | Ảnh và số đếm cập nhật khi nhận thay đổi. Không còn bản cũ mở được trong app. Ghi riêng rủi ro URL bên ngoài. | | |
| D02.4 | Xoá Dũng rồi mời lại bằng mã mới. Thử lại mã, grant và đường dẫn của lần trước. | Mã cũ bị chặn. Lần vào mới có mốc mới và cần tác giả cấp lại. | | |
| Góp ảnh | Chụp, chọn nhiều ảnh, chỉnh ngày và thứ tự, thử quay ngang và từ chối camera. Gửi qua màn soạn và kiểm gửi riêng, địa danh. | Chỉ gửi sau khi chọn album và chặng, xác nhận số người. Hai chế độ loại trừ ẩn nút. Kiểm tra đúng tác giả và không có bản ghi posts, TimeMap. | | |
| GPS và ký | Chạy TripPreviewTest, kiểm EXIF JPEG đã tải trong môi trường thử. Thử relay thiếu cấu hình và từ chối 403. | Bản gốc giữ GPS. Bản nhóm không có GPS. Nếu ký lỗi không chuyển sang Unsigned, không báo thành công giả. | | |
| D04 phần rules | Bình chọn giữ một trong hai ảnh. An xoá Bình khi đang góp. Thử lại ghi ảnh, chặng, grant, phiếu. Kiểm tra từ Chi. | Bình mất quyền, chỉ ảnh đã chọn giữ còn hiện. Không có quyền giả danh người khác hoặc tái dùng mã ảnh đã rút. | | |

Dừng ca nếu lộ ảnh, sai UID hoặc ghi nhầm nơi. Lưu bằng chứng đã che thông tin, giữ bản gốc thử và đối chiếu dữ liệu trước khi chạy lại. Chưa có bằng chứng thiết bị cho 2a, 2b. Các luồng 2c chưa triển khai. Các ca P0 của cả Chuyến đi phải đạt trước khi dùng dữ liệu thật.

## Bổ sung 2b

Dùng cùng thông tin bản dựng và thiết bị ở đầu tài liệu. Hàng đợi, hộp thư và album thử phải trống trước mỗi ca độc lập. Ghi lại mediaId, batchId, position, joinId, intakeId, trạng thái Room, số ảnh, số biên nhận và giờ máy chủ. Không ghi URL hoặc mã mời vào ảnh chụp.

| Ca | Các bước | Mong đợi | Thực tế | Bằng chứng |
|---|---|---|---|---|
| D03.1 | Mỗi máy mở album một lần. Bình và Chi tắt mạng, chọn ảnh, chụp ảnh, chọn chặng khác nhau. Dừng một mục, đổi chặng và xác nhận lại. Đóng tiến trình, mở lại, nối mạng. An kiểm tra từ máy thứ ba. | Lúc mất mạng chỉ có bản cá nhân. Mỗi mã đã xác nhận có đúng một ảnh và một biên nhận. Hai ảnh gần giống khác mã vẫn đủ, thứ tự trong lô đúng. | | |
| D03.2 | Giả lập gián đoạn sau ký, sau tải, sau ghi và trước phản hồi. Khởi động lại, thử chặng cũ rồi đổi chặng. | Đọc biên nhận trước. Giữ mã với cùng đích, chỉ cấp mã mới nếu chưa nhận và đích thay đổi. Không lặp ảnh đã ghi, kể cả vừa rút. | | |
| D03.3 | Làm mạng lỗi liên tiếp, thử tay, giữ riêng và xoá một bản nháp khác. Kiểm tra GPS bằng TripPreviewTest. | Tối đa 5 lần trước khi cần thử tay. Không xoá ảnh gốc. Không có EXIF GPS trên tệp chờ. | | |
| D04.1 | Có bài thường và ảnh chuyến đi đang chờ. Đăng xuất Bình khi đang tải, vào Chi, quay lại Bình. Chạy riêng TripDaoTest khi chủ máy đồng ý. | Cảnh báo riêng cả hai loại. Bài thường bị xoá. Nháp nhóm giữ riêng, Chi không thấy ảnh, đường dẫn, cache hoặc tác vụ của Bình. | | |
| D04.2 | An loại Bình hoặc hạ vai trò trong lúc tải. Đăng nhập lại, thử gửi lại rồi mời vào với joinId mới. | Chặn ghi, giữ nháp cá nhân. Không tự chuyển quyền hoặc dùng nháp của lần vào cũ. | | |
| D07.1 | Hai máy có ảnh chờ. An dừng nhận khi tệp máy kia vừa tải. Thử bằng chủ biên. | Cảnh báo đúng số ảnh trên máy An. Chỉ chủ khoá được. Ảnh đọc được trước đó vẫn hiện, ảnh tới muộn về nháp. | | |
| D07.2 | Máy Bình ngoại tuyến, An khoá rồi mở lại. Bình nối mạng, chờ đồng bộ, mở album rồi xác nhận gửi lại. | Đợt nhận và revision mới. Đợt cũ đã lưu lịch sử. Trước khi xác nhận không phát sinh ảnh. Sau xác nhận đối soát rồi gửi đúng một lần. | | |
| B1–B2 | An hỏi lại cùng chặng, cùng tác giả và người nhận. Bình cấp, rút và mở lại ảnh. | Hiện “Đã hỏi, đang chờ”, đúng danh sách đã cấp, mỗi người có một hành động phù hợp. | | |
| B3–B4 | Gửi từ màn soạn. Xoay máy sau khi gửi, cuộn lại lưới rồi mở ảnh lớn. Đổi UID. | Không chọn lại ảnh. Ô lưới dùng bản 360 px, có RAM, không ghi cache Coil xuống đĩa. Phiên mới không sử dụng ảnh cũ. | | |
| B5–B6 | Xem danh sách mời, yêu cầu, màn đồng ý. Mất mạng rồi mất quyền ở hai lượt riêng. | Có tên và @username thay UID. Mất mạng có màn nháp. Bị từ chối quyền thì ẩn album, báo mất tư cách. | | |
| C2 | Bình chọn giữ một ảnh, rời nhóm. Từ danh sách Chuyến đi, mở ảnh cho giữ rồi rút. Thử đọc ảnh khác. | Chỉ truy cập được ảnh của mình đã cho giữ. Rút xong nhóm không còn thấy ảnh trong app. Không mở lại quyền xem album. | | |
