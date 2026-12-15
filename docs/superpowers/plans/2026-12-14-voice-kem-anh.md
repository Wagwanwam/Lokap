# Voice kèm ảnh – Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. Steps dùng `- [ ]`.

**Goal:** Đăng ảnh kèm voice tự ghi ≤ 30 s; bạn bè chạm ▶ để nghe.
**Architecture:** Audio lên Cloudinary `video/upload` cùng folder + public_id với ảnh; post có `audioUrl`, `audioDurationMs`; ghi âm ở UI, ViewModel chỉ nhận path + duration; một `VoicePlayback` dùng chung để phát.
**Tech Stack:** Kotlin, Compose, MediaRecorder/MediaPlayer, Room, WorkManager, Firestore rules, relay Node (Vercel).
**Spec:** `docs/superpowers/specs/2026-12-14-voice-kem-anh-design.md`

## Global Constraints
- Tối đa 30 000 ms; < 800 ms thì bỏ bản ghi. AAC/MPEG_4, mono, 44 100 Hz, 48 kbps, đuôi `.m4a`.
- Rules: `audioUrl` khớp `^https://res[.]cloudinary[.]com/<cloud>/video/upload/(v[0-9]+/)?` + imagePublicId + `[.][A-Za-z0-9]{2,5}$`; `audioDurationMs` int 1..30000; hai field đi cùng nhau; không sửa được sau khi tạo.
- Không commit (CLAUDE.md nhóm).

## Review Focus
1. Từ chối quyền micro → không crash, chạm lại thì xin lại / mở Cài đặt. (kiểm tay)
2. Bản ghi quá ngắn (chạm nhầm) → không gắn voice. (test VM: OnVoiceRecorded 300 ms bị bỏ)
3. Worker chạy lại sau khi audio đã upload → không lỗi do overwrite=false. (Cloudinary trả asset cũ, như ảnh)
4. Bài cũ không có audio → PostCard không hiện nút; rules vẫn nhận bài không audio. (rules test)
5. Phát bài B khi A đang phát → A dừng; cuộn A khỏi màn → dừng. (kiểm tay)

---

### Task 1: Rules + relay
**Files:** `firebase/firestore.rules`, `firebase/tests/rules.test.js`, `firebase/functions/src/cloudinary.js`, `firebase/functions/src/account-deletion.js`, tests tương ứng.
- [ ] Test rules: bài có audio hợp lệ → OK; audio URL `image/upload` → fail; audio public id khác → fail; duration 0 / 30001 / thiếu duration → fail; update đổi audioUrl → fail.
- [ ] Sửa `validNewPost` (thêm 2 key vào hasOnly + `validAudio(d)`).
- [ ] `createCloudinaryAdmin(..., { resourceType })` mặc định `image`; account deletion xoá prefix `lokap/posts/<uid>/` thêm với `video`. Test relay.
- [ ] `npm test` (rules: emulators:exec, port 8181 nếu 8080 bận) + `node --test` trong functions.

### Task 2: Dữ liệu app
**Files:** `domain/model/Post.kt` (+`audioUrl: String? = null`, `audioDurationMs: Long? = null`), `domain/repository/PostRepository.kt` (PostDraft +`audioPath: String? = null`, `audioDurationMs: Long? = null`), `data/local/LokapDatabase.kt` (+3 cột, version 3, `MIGRATION_2_3`, markSent nhận audioUrl), `di/AppModule.kt` (addMigrations), `data/remote/FirestoreSchema.kt` (AUDIO_URL, AUDIO_DURATION_MS), `data/remote/CloudinaryUploader.kt` (`uploadPostAudio(file, authorId, postId): UploadedImage`, resource video), `FirestorePostRepository.kt` (createPost copy audio vào pending dir; upload audio sau ảnh; commitPost ghi 2 field; toEntity/toDomain), `FirestoreContentRepository.photoReply` không đổi.
- [ ] Test: `PostEntity` → Post mang audio (local ưu tiên); test VM ở Task 3 phủ PostDraft.
- [ ] `./gradlew --no-daemon :app:testDebugUnitTest` xanh.

### Task 3: Composer
**Files:** `core/audio/VoiceRecorder.kt`, `feature/composer/ComposerContract.kt` (+`voicePath`, `voiceDurationMs`; actions `OnVoiceRecorded(path, durationMs)`, `OnRemoveVoice`), `ComposerViewModel.kt`, `ComposerScreen.kt` (hàng voice dưới PageDots: nút mic giữ-để-ghi / chip ▶ 0:12 ✕), Manifest RECORD_AUDIO.
- [ ] Test VM: ghi 12 000 ms → state có voice, gửi → PostDraft có audioPath/duration; 300 ms → bỏ; > 30 000 → kẹp 30 000; OnRemoveVoice → null.

### Task 4: Phát trong PostCard
**Files:** `core/audio/VoicePlayback.kt`, `feature/post/PostCard.kt` (nút ▶/⏸ + vòng tiến trình + "0:12" góc dưới trái ảnh, DisposableEffect dừng khi rời).
- [ ] Build debug, cài lên emulator (hỏi trước khi bật emulator), ghi + gửi + phát thử.
