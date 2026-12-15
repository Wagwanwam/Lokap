# Lối vào Bạn bè · Dấu chân · Dấu mộc trong Hồ sơ, mic vào bảng ✨ (thiết kế ngắn)

Ngày 15/12/2026, nhánh `Thuan`. Người dùng duyệt hướng "Làm trên Thuan trước".

## Vì sao
Trên bản đang chạy, danh sách bạn chỉ mở được khi chạm con số "Bạn bè", tab "Dấu chân" chỉ có bản đồ và
các tỉnh đã đến, còn dấu mộc chưa có chỗ xem. Người dùng không tự tìm ra. Mục tiêu: các mục này có lối vào
thấy ngay trong Hồ sơ. Nút mic dưới ảnh chuyển vào bảng ✨ để màn soạn gọn hơn.

## Làm
- **Hồ sơ của mình:** dưới hàng nút "Chỉnh sửa hồ sơ" có hàng 3 ô icon + chữ: Bạn bè · Dấu chân · Dấu mộc.
  Hồ sơ người khác không có hàng này. Con số "Dấu chân" (của mình) cũng mở màn Dấu chân.
- **Bạn bè:** mở màn danh sách bạn có sẵn (`Route.Friends`).
- **Dấu chân (màn mới):** đầu màn "X/34 tỉnh thành". Mục "Đã đến": mỗi tỉnh một dòng, ảnh mới nhất, tên,
  số ảnh, ngày đến lần đầu, mới đến gần nhất ở trên. Mục "Chưa đến": các tỉnh còn lại theo thứ tự danh mục,
  để mờ. Chạm tỉnh nào cũng mở album tỉnh đó.
- **Dấu mộc (màn mới):** lưới con dấu tròn, mỗi địa danh mình từng đăng ảnh có gắn địa danh là một dấu:
  tên địa danh, tỉnh, ngày lần đầu, số ảnh. Chạm mở trang địa danh. Địa danh đã bị gỡ vẫn giữ dấu bằng
  tên lưu trong bài, chạm không mở gì. Chưa có dấu: trạng thái trống.
- Cùng cách lọc bài như tab Dấu chân hiện có: bài đã gửi (SENT), không phải bài gửi riêng (DIRECT).
- **Mic:** bỏ hàng mic dưới ảnh. Bảng ✨ thêm dòng ghi âm dưới lưới khung (giữ để ghi, thả để dừng, tối đa
  30 giây; đã ghi thì nghe thử hoặc xoá ngay trong bảng). Ảnh đã có ghi âm: nút ✨ hiện chấm mic nhỏ.

## Không làm
- Album chung: chỉ có ở `wip/onboarding-ui`, luật production chưa có phần chuyến đi. Thêm ô thứ 4 khi gộp.
- Không đổi Firestore, rules hay relay. Không xem Dấu chân / Dấu mộc của người khác.

## Hướng đã cân nhắc
- **A. Làm trên Thuan (chọn):** chạy ngay trên production, không đụng nhánh chung.
- B. Gộp `wip/onboarding-ui` vào Thuan trước: có Album chung nhưng xung đột lớn ở màn soạn, album và
  Đợt 4a báo lỗi quyền trên máy thật tới khi nhóm deploy.

## Để người làm tự quyết
Tên package, icon cụ thể, bố cục chi tiết theo quy chuẩn tối giản và cỡ cửa sổ trong `CLAUDE.md`.
