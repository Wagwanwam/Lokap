# Lối vào Bạn bè · Dấu chân · Dấu mộc + mic trong bảng ✨ — kế hoạch

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Hồ sơ của mình có hàng lối vào Bạn bè / Dấu chân / Dấu mộc; thêm màn Dấu chân (đủ 34 tỉnh) và Dấu mộc (theo địa danh); nút mic chuyển vào bảng ✨ của màn soạn.

**Architecture:** Gói mới `feature/passport`: hàm thuần tính danh sách tỉnh và con dấu từ bài của mình, một `PassportViewModel` dùng chung cho hai màn, hai route mới. Hồ sơ chỉ thêm action/effect và một hàng ô. Màn soạn chỉ dời `VoiceRecordRow` vào `StampPickerPopup`.

**Tech Stack:** Kotlin 2.2.10, Compose M3, Hilt, Navigation type-safe route, JUnit4 + coroutines-test.

**Spec:** `docs/superpowers/specs/2026-12-15-loi-vao-ho-so-va-mic-design.md`

## Global Constraints

- Nhánh `Thuan`. Không commit / push khi chưa được bảo (CLAUDE.md); bước "Commit" của skill bỏ qua.
- Không đổi Firestore, rules, relay.
- Lọc bài như tab Dấu chân: `sendState == SENT && audience != DIRECT`.
- Tổng tỉnh = `ProvinceCatalog.allProvinces` (34). Mã tỉnh lạ thì bỏ qua.
- Quy chuẩn tối giản: icon ≥ 24dp, vùng chạm ≥ 48dp, contentDescription tiếng Việt, không `.height` cố định cho nút/thanh, danh sách `centeredMaxWidth(ListMaxWidth)`.
- Build/test: `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew --no-daemon …`.

## Review Focus

1. Bài gắn địa danh đã bị gỡ khỏi danh sách địa danh → vẫn có dấu, tên lấy `location.placeName`, `landmarkAvailable = false` (chạm không mở). Test ở Task 1.
2. Bài có `provinceCode` không có trong danh mục (mã cũ 63 tỉnh) hoặc null → không tính, không lỗi. Test ở Task 1.
3. Bài PENDING / FAILED / DIRECT → không tính vào Dấu chân lẫn Dấu mộc. Test ở Task 1.
4. Đang giữ mic trong bảng ✨ mà bảng đóng (chạm ra ngoài) → huỷ bản ghi, `OnRecordingChanged(false)` được gửi, nút Gửi mở lại. Kiểm tay trên máy (Task 5).
5. Hồ sơ người khác → không có hàng lối vào, con số "Dấu chân" không bấm được. Kiểm tay + preview.

---

### Task 1: Hàm tính Dấu chân và Dấu mộc

**Files:**
- Create: `app/src/main/java/vn/nhom2/lokap/feature/passport/PassportModels.kt`
- Test: `app/src/test/java/vn/nhom2/lokap/feature/PassportLogicTest.kt`

**Interfaces — Produces:**
- `data class ProvinceFootprintUi(code: String, name: String, postCount: Int, coverUrl: String?, firstVisit: Instant?, lastVisit: Instant?)`, `val visited get() = postCount > 0`
- `data class DiscoveryStampUi(key: String, landmarkId: String, name: String, provinceName: String?, postCount: Int, coverUrl: String?, firstVisit: Instant, landmarkAvailable: Boolean)`
- `fun passportPosts(posts: List<Post>): List<Post>`
- `fun buildProvinceFootprints(posts: List<Post>, provinces: List<Province>): List<ProvinceFootprintUi>` — đủ mọi tỉnh; đã đến trước (lastVisit giảm dần), chưa đến sau theo thứ tự danh mục. coverUrl = ảnh mới nhất.
- `fun buildDiscoveryStamps(posts: List<Post>, landmarks: List<Landmark>): List<DiscoveryStampUi>` — nhóm theo `location.landmarkId`; tên = landmark.name ?: placeName ?: "Địa danh"; provinceName = landmark.provinceName (rỗng thì location.provinceName); sắp firstVisit giảm dần (dấu mới nhất trên cùng).

- [ ] **Step 1: Viết test** `PassportLogicTest`:
  - `footprints_listAllProvinces_visitedFirst`: 3 bài (2 Đà Nẵng, 1 Huế mới hơn) → size == 34, [0].code == "hue", [1].code == "da-nang" postCount 2, [2].visited == false, phần chưa đến theo thứ tự danh mục.
  - `footprints_skipUnknownProvinceAndUnsentAndDirect`: bài mã "quang-nam" (cũ), bài PENDING, bài FAILED, bài DIRECT → không tỉnh nào visited.
  - `stamps_groupByLandmark_newestFirst_andFallbackName`: 2 bài landmark "cau-rong" (có trong landmarks) + 1 bài landmark "da-xoa" placeName "Chợ cũ" (không có trong landmarks) → 2 dấu; "cau-rong" postCount 2, firstVisit = bài sớm hơn, landmarkAvailable true; "da-xoa" name "Chợ cũ", landmarkAvailable false; bài không có landmarkId không tạo dấu.
- [ ] **Step 2:** `./gradlew --no-daemon :app:testDebugUnitTest --tests '*PassportLogicTest'` → FAIL (chưa có hàm).
- [ ] **Step 3:** Viết `PassportModels.kt` theo Interfaces.
- [ ] **Step 4:** Chạy lại → PASS.

### Task 2: PassportViewModel + route + hai màn

**Files:**
- Create: `feature/passport/PassportViewModel.kt`, `feature/passport/FootprintsScreen.kt`, `feature/passport/StampsScreen.kt`
- Modify: `core/navigation/Route.kt` (+ `data object Footprints`, `data object Stamps`), `core/navigation/AppNavHost.kt` (gọi `footprintsScreen(navController)`, `stampsScreen(navController)`)

**Interfaces:**
- Consumes: Task 1.
- Produces: `data class PassportUiState(isLoading: Boolean = true, isOffline: Boolean = false, errorMessage: String? = null, footprints: List<ProvinceFootprintUi> = emptyList(), stamps: List<DiscoveryStampUi> = emptyList())` với `visitedCount`, `totalCount`; `PassportViewModel @Inject constructor(auth: AuthRepository, posts: PostRepository, landmarks: LandmarkRepository)` có `uiState: StateFlow<PassportUiState>`, `fun retry()`. Nạp: `auth.currentUser` → `observeUserPosts(me)` combine `landmarks.landmarks`; nền `refreshUserPosts(me)` (lỗi mạng → isOffline) và `landmarks.refresh(force = false)`.
- `fun NavGraphBuilder.footprintsScreen(navController)` — chạm tỉnh → `Route.RegionAlbum(RegionLevel.PROVINCE.name, code)`.
- `fun NavGraphBuilder.stampsScreen(navController)` — chạm dấu có `landmarkAvailable` → `Route.Landmark(landmarkId)`.

- [ ] **Step 1: Test** thêm vào `PassportLogicTest`: `viewModel_loadsFootprintsAndStampsForMe` dùng `FakeAuthRepository`, `FakePostRepository`, `FakeLandmarkRepository` → sau `advanceUntilIdle`, `isLoading == false`, `footprints.size == 34`, `visitedCount` == số tỉnh hợp lệ trong bài của người dùng mẫu (tính bằng chính `buildProvinceFootprints` trên `observeUserPosts(me).first()`).
- [ ] **Step 2:** Chạy → FAIL.
- [ ] **Step 3:** Viết ViewModel, route, hai màn:
  - Dấu chân: top bar (← , "Dấu chân", chip "X/34"); LazyColumn: tiêu đề "Đã đến", dòng tỉnh (ảnh 56dp bo góc, tên đậm, "N ảnh · dd/MM/yyyy"), tiêu đề "Chưa đến", dòng tỉnh mờ (icon vị trí viền, tên màu phụ). Mọi dòng chạm được, ≥ 56dp.
  - Dấu mộc: top bar (← , "Dấu mộc", chip số dấu); `LazyVerticalGrid(GridCells.Adaptive(104.dp))`; ô = con dấu tròn viền kép màu primary, ảnh bìa bên trong (không có ảnh thì icon), xoay nhẹ -6°, bên dưới tên (2 dòng) + ngày. Trống: `EmptyState("Chưa có dấu mộc")`.
  - Loading: `LokapPulseLoader`/shimmer có sẵn; lỗi: `ErrorState` + retry; offline: `OfflineBanner`.
- [ ] **Step 4:** Chạy test → PASS; `:app:compileDebugKotlin` xanh.

### Task 3: Hàng lối vào trong Hồ sơ

**Files:**
- Modify: `feature/profile/ProfileContract.kt` (+ `ProfileAction.OpenFootprints`, `ProfileAction.OpenStamps`, `ProfileEffect.NavigateToFootprints`, `ProfileEffect.NavigateToStamps`), `ProfileViewModel.kt`, `ProfileScreen.kt`

- [ ] **Step 1: Test** trong `PassportLogicTest`: `profile_openFootprintsAndStamps_emitEffects` → gửi hai action, nhận đúng hai effect theo thứ tự.
- [ ] **Step 2:** Chạy → FAIL.
- [ ] **Step 3:** VM ánh xạ action → effect. `ProfileRoute` thêm `onNavigateToFootprints`, `onNavigateToStamps`; `profileScreen()` nối `Route.Footprints` / `Route.Stamps`. Header (chỉ `isMe`): sau hàng "Chỉnh sửa hồ sơ" thêm `ProfileShortcutRow` 3 ô bằng nhau (icon 24dp trên, chữ dưới; nền `primarySoft`, ≥ 64dp cao): People "Bạn bè" → OpenFriends, Footprint/LocationOn "Dấu chân" → OpenFootprints, Verified/Approval "Dấu mộc" → OpenStamps. Con số "Dấu chân" bấm được khi `isMe` → OpenFootprints.
- [ ] **Step 4:** Test PASS; compile xanh.

### Task 4: Mic vào bảng ✨

**Files:**
- Modify: `feature/composer/ComposerScreen.kt`

- [ ] **Step 1:** Bỏ `VoiceRecordRow` khỏi cột chính (và Spacer đi kèm).
- [ ] **Step 2:** `StampPickerPopup` thêm tham số `voiceContent: @Composable () -> Unit`; dưới lưới: đường kẻ mảnh + `voiceContent()` căn giữa. Gọi với `VoiceRecordRow(...)` cũ (cùng tham số). Chọn khung vẫn đóng bảng; ghi âm không đóng bảng.
- [ ] **Step 3:** `ComposerSideButton` thêm `badge: Boolean = false`; nút ✨ truyền `state.voicePath != null` → chấm tròn primary 18dp góc trên phải có icon Mic 12dp; contentDescription nút ✨ = "Chọn khung ảnh, ghi âm" (+ ", đã có ghi âm" khi badge).
- [ ] **Step 4:** `:app:compileDebugKotlin` xanh; toàn bộ `:app:testDebugUnitTest` xanh.

### Task 5: Kiểm trên máy

- [ ] `adb devices -l` (có máy thật mới chạy; không tự bật emulator). Cài debug lên máy đang có bản debug (cùng khoá), kiểm `mCurrentFocus` là `vn.nhom2.lokap` trước mỗi lần chạm.
- [ ] Hồ sơ: hàng 3 ô; mở Bạn bè, Dấu chân, Dấu mộc; chạm tỉnh → album; chạm dấu → địa danh.
- [ ] Màn soạn: không còn hàng mic; ✨ có dòng ghi âm; giữ ghi 2–3 s → nghe thử được, nút ✨ có chấm mic; đóng bảng giữa lúc giữ → không kèm voice.
- [ ] Chụp màn hình vào `docs/screenshots/2026-12-15-loi-vao/`.
