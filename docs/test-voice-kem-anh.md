# Test thủ công: voice kèm ảnh (14/12/2026)

## Chuẩn bị
- [ ] Đẩy rules mới trước khi thử, nếu không bài có voice bị Firestore từ chối: `cd firebase && npm run deploy`.
- [ ] Deploy relay (Vercel) để xoá bài / xoá tài khoản dọn cả file voice. Không deploy thì voice vẫn đăng và phát được.
- [ ] Cài bản mới lên máy. Máy Honor đang có bản release nên cài bằng `./gradlew :app:installRelease` để giữ dữ liệu.
- [ ] Cần 2 tài khoản là bạn bè (A ghi voice, B nghe).

## Ghi âm trong màn soạn bài (máy A)
1. [ ] Chụp ảnh. Dưới hàng chấm có nút mic.
2. [ ] Chạm mic lần đầu: hiện hộp xin quyền micro.
3. [ ] Từ chối: báo "Cần quyền micro…". Từ chối lần 2 (chọn không hỏi lại): chạm mic mở Cài đặt của app.
4. [ ] Cho phép, rồi giữ mic: viền đỏ, đồng hồ chạy "0:03 / 0:30". Thả ra: hiện nút ▶ + thời lượng + nút ✕.
5. [ ] Chạm rồi thả ngay (dưới 1 giây): không gắn voice, vẫn chỉ có nút mic.
6. [ ] Giữ quá 30 giây: tự dừng ở 0:30 dù còn giữ tay.
7. [ ] Chạm ▶ nghe thử: phát đúng giọng, vòng tiến trình chạy, chạm lần nữa thì dừng.
8. [ ] Chạm ✕: voice mất, quay về nút mic. Ghi lại được.
9. [ ] Đang có cuộc gọi hoặc app khác giữ micro: báo "Không mở được micro", app không văng.

## Gửi bài
10. [ ] Gửi bài có voice (Bạn bè): feed A hiện "Đang gửi", có nút ▶ phát được ngay khi chưa gửi xong.
11. [ ] Gửi xong: ▶ vẫn phát (lúc này phát từ Cloudinary).
12. [ ] Gửi bài không ghi voice: không có nút ▶ trên ảnh.
13. [ ] Bật chế độ máy bay, gửi bài có voice, rồi tắt: bài tự gửi lên và vẫn có voice.
14. [ ] Gửi bài Công khai và gửi riêng cho 1 người: đều có voice.

## Nghe (máy B)
15. [ ] Feed Bạn bè thấy bài của A có nút ▶ ở góc dưới trái ảnh, đúng thời lượng.
16. [ ] Lướt qua: không tự phát. Chạm ▶ mới phát.
17. [ ] Đang phát bài 1, chạm ▶ bài 2: bài 1 dừng, bài 2 phát.
18. [ ] Đang phát, cuộn bài khỏi màn hình: tiếng dừng.
19. [ ] Đang phát, bấm Home hoặc tắt màn hình: tiếng dừng.
20. [ ] Mở chi tiết bài: cũng có nút ▶ và phát được.
21. [ ] Mất mạng rồi chạm ▶: nút đổi thành "Thử lại", có mạng chạm lại thì phát.
22. [ ] Người lạ (không phải bạn) không thấy bài bạn bè, nên không nghe được voice.
23. [ ] B đăng lại bài công khai có voice của A: bài đăng lại vẫn có ▶.

## Dữ liệu cũ và xoá
24. [ ] Cập nhật từ bản cũ: bài đang chờ gửi trước khi cập nhật vẫn còn (migration Room không xoá bảng).
25. [ ] Bài cũ (không voice) vẫn hiện bình thường.
26. [ ] A xoá bài có voice: bài biến mất ở cả hai máy (cần relay mới để file voice trên Cloudinary cũng bị xoá).

## Đã kiểm tự động
- Rules: 109/109 test (bài có voice hợp lệ; URL sai loại, sai bài, sai người; độ dài 0, quá 30 000 ms, số lẻ; không thêm/sửa voice sau khi đăng).
- Relay: 73/73 test (xoá voice khi xoá bài và xoá tài khoản).
- App: 479/479 unit test, có 4 test mới cho ghi voice trong màn soạn bài.
