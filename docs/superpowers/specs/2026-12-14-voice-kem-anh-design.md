# Voice kèm ảnh (design ngắn, 14/12/2026)

## Mục đích
Ảnh Lokap kèm giọng nói thật của người chụp (≤ 30 giây), bạn bè chạm để nghe. Làm Lokap khác Locket hơn là caption 45 ký tự. Nhạc nền để đợt sau.

## Mục tiêu / không làm
- Có: ghi âm trong composer (giữ để ghi, thả để dừng), nghe thử, xoá; nút ▶ trên thẻ ảnh ở mọi nơi dùng PostCard; chạm để phát, một bài phát một lúc, rời thẻ thì dừng.
- Không: tự phát khi lướt; sửa/thêm voice sau khi đăng; bài chỉ có voice; voice trong thẻ trả lời ảnh ở chat (`replyTo`); nhạc nền.
- Thất bại dù chạy được: voice làm bài gửi chậm/lỗi nhiều hơn bài không voice; lộ voice cho người không được xem ảnh.

## Ràng buộc
- Firebase Spark, không Cloud Functions; Cloudinary free; relay Vercel đã có.
- Rules phải chặt như ảnh: không gắn được file âm thanh của người khác vào bài mình.

## Cách làm đã chọn (so với phương án khác)
| Phương án | Đánh đổi | Chọn |
| --- | --- | --- |
| Cloudinary `video/upload`, cùng thư mục và public_id với ảnh (`lokap/posts/<uid>/<postId>`) | Ảnh và video là 2 không gian tên riêng nên không trùng; relay **không cần sửa** để ký (chữ ký không ràng buộc loại tài nguyên); rules kiểm URL audio = `video/upload/` + imagePublicId | ✔ |
| Thêm `kind: audio` vào relay, thư mục `lokap/audio/<uid>` | Rõ ràng hơn nhưng phải deploy relay trước app, relay cũ trả 400 → mọi bài voice lỗi | |
| Lưu audio ở Firebase Storage | Spark không còn cho Storage miễn phí, thêm dịch vụ mới | |

## Quyết định
- Ghi: MediaRecorder, MPEG_4/AAC, mono, 44.1 kHz, 48 kbps, tối đa 30 s, < 0,8 s thì bỏ. Ghi ở UI (composable), ViewModel chỉ nhận `path + durationMs` → ViewModel không phụ thuộc Android, test được.
- Phát: một `VoicePlayback` dùng chung (MediaPlayer), StateFlow trạng thái; phát bài khác thì dừng bài cũ; thẻ rời màn hình (dispose) thì dừng.
- Dữ liệu Firestore (tuỳ chọn, chỉ lúc tạo): `audioUrl` (string), `audioDurationMs` (int 1..30000). Không thêm `audioPublicId` (trùng imagePublicId).
- Room: cột `localAudioPath`, `remoteAudioUrl`, `audioDurationMs`; migration 2→3 bằng ALTER TABLE (không xoá bài chờ gửi).
- Upload: worker upload ảnh rồi audio (cùng public_id, `overwrite=false` nên thử lại an toàn), rồi ghi post. File audio mất trên máy thì gửi bài không voice.
- Xoá tài khoản: relay xoá thêm `video/upload` theo prefix `lokap/posts/<uid>/`. Xoá 1 bài: như ảnh, file mồ côi (quy tắc 6).
- Quyền RECORD_AUDIO xin lúc chạm mic lần đầu; bị chặn hẳn thì mở Cài đặt app.

## Để người làm tự quyết
Vị trí/kiểu nút trong composer và PostCard theo design system hiện có; tên file/lớp.
