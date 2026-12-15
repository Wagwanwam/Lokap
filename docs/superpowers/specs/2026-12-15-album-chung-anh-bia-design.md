# Album chung: ảnh bìa nổi bật + lịch chọn ngày (15/12/2026)

## Ý định
Người dùng thấy phần Album chung thô (nút, thẻ mặc định của Material) so với màn Hồ sơ, muốn thêm icon và làm đẹp hơn. Ô ngày đang phải gõ tay dd/mm/yyyy; họ muốn bấm vào là hiện cuốn lịch, và chỉ chọn được từ hôm nay trở đi.

## Hướng đã chọn (người dùng chọn 15/12, qua câu hỏi có hình phác)
- **Ảnh bìa nổi bật** (đã chọn): giống phong cách màn Hồ sơ, thêm ảnh bìa lớn (ảnh mới nhất) ở mỗi thẻ album và ở đầu album. Đánh đổi: danh sách phải đọc thêm ảnh cho mỗi album.
- Theo kiểu màn Hồ sơ, không ảnh bìa: không tốn thêm lượt đọc, kém nổi bật hơn.
- Giữ bố cục, chỉ thêm icon: ít thay đổi nhất, vẫn thô.

Ngày chụp lúc góp ảnh: **chỉ tới hôm nay** (người dùng chọn). Ảnh không thể chụp ở tương lai.

## Mục tiêu
- Danh sách album: 2 ô thao tác (Tạo album, Quét mã), thẻ album có ảnh bìa 16:9, nhãn trạng thái (Sắp tới, Đang đi, Đã xong) trên ảnh, tên, icon lịch kèm khoảng ngày. Album chưa có ảnh dùng nền chuyển màu hồng–tím kèm icon.
- Trong album: ảnh bìa lớn (ảnh mới nhất), nút Sửa tròn trên ảnh (chủ album). Thẻ thông tin gồm ngày, vai trò (icon), số ảnh, người, chặng. Hàng ô thao tác: Góp ảnh, Chụp, Thành viên, Thêm chặng nếu có quyền. Đầu mỗi chặng có icon cờ, ngày, địa điểm. Tên người gửi đè lên ảnh, có nền tối.
- Thành viên: thẻ mời (ô @tên + nút gửi, nút tạo QR), mỗi người có avatar chữ cái và nhãn vai trò kèm icon.
- Lời mời: thẻ giữa màn có icon và nút Tham gia lớn.
- Ô ngày: bấm vào mở DatePickerDialog (Material 3, chỉ dạng lịch, không đổi sang gõ tay).
  - Ngày bắt đầu album: từ hôm nay trở đi.
  - Ngày kết thúc: từ max(ngày bắt đầu, hôm nay).
  - Chặng: trong [max(ngày bắt đầu album, hôm nay), ngày kết thúc album].
  - Ngày chụp: trong [ngày bắt đầu album, min(ngày kết thúc album, hôm nay)].
  - Khi sửa: ngày đã lưu vẫn hợp lệ dù đã qua, chỉ ngày mới chọn phải theo luật.

## Không làm
- Không đổi rules, không deploy, không đổi dữ liệu Firestore.
- Không lưu ảnh nhóm xuống đĩa (giữ luật cũ: chỉ bộ đệm RAM).
- Không ép luật "từ hôm nay" ở rules: chỉ app kiểm.

## Ràng buộc
- Quy chuẩn tối giản trong CLAUDE.md: icon ≥ 24dp, vùng chạm ≥ 48dp, contentDescription tiếng Việt, bớt chữ, không đặt chiều cao cố định cho nút/ô, màn có ô nhập phải cuộn + imePadding.
- Rules đọc ảnh nhóm: truy vấn theo từng lần vào nhóm (`tenures/{joinId}/photos`, `state == active`). Người đã rời thì chỉ đọc được ảnh `keepOnLeave`.

## Cách làm (quyết định của người làm)
- Ảnh bìa ở danh sách:
  - `TripRepository.covers(uid, tripIds)`. Với mỗi album, đọc thành viên `active == true`, rồi lấy ảnh mới nhất của từng người (orderBy submittedAt desc, limit 1) và chọn ảnh mới nhất.
  - Mỗi album khoảng 2 × số thành viên lượt đọc. Bị chặn hoặc lỗi quyền thì bỏ qua, coi như không có ảnh bìa.
  - Danh sách hiện ngay, ảnh bìa về sau. Ảnh bìa cũ giữ lại khi tải lại danh sách.
- Ảnh bìa trong album: `photos.first()` (đã sắp mới nhất trước), không đọc thêm.
- Ô múi giờ ẩn đi: album mới lấy múi giờ của máy, album cũ giữ múi giờ đã lưu.
- Luật ngày viết thành hàm thuần (`TripDateRules`) để unit test. Lịch đổi qua lại LocalDate và mili-giây UTC.

## Để người làm tự quyết
Màu nhãn trạng thái lấy từ token có sẵn, chi tiết khoảng cách và bo góc theo `LokapShapes`/`Spacing`.
