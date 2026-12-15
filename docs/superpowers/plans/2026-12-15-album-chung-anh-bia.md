# Album chung: ảnh bìa nổi bật + lịch chọn ngày · Kế hoạch thực hiện

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Thiết kế lại phần Album chung với ảnh bìa, icon và thẻ theo kiểu màn Hồ sơ. Thay ô gõ ngày bằng lịch chỉ cho chọn ngày hợp lệ.

**Architecture:**
- Phần luật ngày và trạng thái album là hàm thuần trong domain, có unit test.
- Ảnh bìa ở danh sách do repository đọc thêm sau khi danh sách đã hiện. Ảnh bìa trong album lấy từ ảnh đã tải.
- Giao diện tách 4 file: lịch, thành phần dùng chung, màn danh sách + form, màn trong album + thành viên.

**Tech Stack:** Kotlin 2.2.10, Jetpack Compose + Material 3 (BOM 2026.02.01: `DatePickerDialog`, `SelectableDates`), Hilt, Firestore, Coil 3, JUnit4 + Compose UI test.

**Spec:** `docs/superpowers/specs/2026-12-15-album-chung-anh-bia-design.md`

## Global Constraints

- Icon ≥ 24dp, vùng chạm ≥ 48dp, mọi icon bấm được có contentDescription tiếng Việt. Bớt chữ, không thêm dòng giải thích.
- Không đặt `.height` cố định cho nút, ô, thanh. Màn có ô nhập phải cuộn và có `imePadding`. Preview có `@LokapAdaptivePreviews`.
- Không sửa `firebase/firestore.rules`, không deploy.
- Ảnh nhóm chỉ đệm trong RAM (`diskCachePolicy(CachePolicy.DISABLED)`).
- Firestore lưu ngày `yyyy-MM-dd`, màn hình hiện `dd/MM/yyyy` (`TripDates`).
- **Không commit, không push** (CLAUDE.md của nhóm). Mỗi task kết thúc bằng chạy test, không có bước commit.
- Build: `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`. Unit test dùng `--rerun`, vì sửa chỉ chú thích thì Gradle báo UP-TO-DATE.
- Máy thử: Honor `AXSCVB5304005477` (bản debug) và Samsung `R5CT633JEEE` (bản release, khoá `CN=Lokap`).
  - Luôn thêm `-s` khi gọi adb.
  - Trước mỗi lệnh `input`, kiểm `mCurrentFocus` là `vn.nhom2.lokap`.

## Review Focus

1. **Sửa album có ngày đã qua:** ngày đã lưu vẫn hợp lệ, chỉ đổi tên thì nút Xác nhận không bị khoá. Test `savedPastDatesStayValid` ở Task 1.
2. **Album đã qua ngày kết thúc:** không còn ngày chặng nào chọn được. Form chặng báo rõ và khoá nút. Test `stageRangeNullAfterEnd` ở Task 1.
3. **Album chưa bắt đầu:** không có ngày chụp hợp lệ nên ô Ngày chụp ẩn đi. Test `takenRangeNullBeforeStart` ở Task 1.
4. **Lệch ngày giữa LocalDate và mili-giây UTC của lịch:** chọn 15/12 trên máy UTC+7 phải ra đúng 15/12. Test `pickerMillisRoundTrip` ở Task 1.
5. **Đọc ảnh bìa lỗi** (bị chặn, mất mạng): danh sách vẫn hiện, thẻ dùng nền chuyển màu, không báo lỗi. Test `coverFailureKeepsList` ở Task 2.

---

### Task 1: Luật ngày và trạng thái album

**Files:**
- Create: `app/src/main/java/vn/nhom2/lokap/domain/collab/TripDateRules.kt`
- Test: `app/src/test/java/vn/nhom2/lokap/collab/TripDateRulesTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  enum class TripStatus { UPCOMING, ONGOING, DONE }
  object TripDateRules {
      fun status(info: TripInfo, today: LocalDate): TripStatus
      fun startAllowed(day: LocalDate, today: LocalDate, saved: LocalDate?): Boolean
      fun endAllowed(day: LocalDate, start: LocalDate, today: LocalDate, saved: LocalDate?): Boolean
      fun stageRange(info: TripInfo, today: LocalDate): ClosedRange<LocalDate>?   // null: album đã qua
      fun stageAllowed(day: LocalDate, info: TripInfo, today: LocalDate, saved: LocalDate?): Boolean
      fun takenRange(info: TripInfo, today: LocalDate): ClosedRange<LocalDate>?   // null: album chưa bắt đầu
      fun toPickerMillis(day: LocalDate): Long      // nửa đêm UTC, đúng kiểu DatePicker dùng
      fun fromPickerMillis(millis: Long): LocalDate
  }
  ```

- [ ] **Step 1: Viết test (today = 2026-12-15, `info(a,b)` = TripInfo("t","T",a,b,"Asia/Ho_Chi_Minh"))**
  - `statusFollowsDates`:
    - `16/12–18/12` là UPCOMING.
    - `14/12–15/12` là ONGOING.
    - `10/12–14/12` là DONE.
  - `startFromToday`:
    - 14/12 bị từ chối.
    - 15/12 và 20/12 chọn được.
  - `endNotBeforeStartOrToday`:
    - Với `start=16/12`: 15/12 bị từ chối, 16/12 chọn được.
    - Với `start=10/12`: 12/12 bị từ chối, 15/12 chọn được.
  - `savedPastDatesStayValid`:
    - `startAllowed(10/12, today, saved=10/12)` cho phép.
    - `startAllowed(11/12, today, saved=10/12)` từ chối.
    - `endAllowed(12/12, start=10/12, today, saved=12/12)` cho phép.
  - `stageRangeNullAfterEnd`:
    - `info(10/12,20/12)` ra `15/12..20/12`.
    - `info(16/12,18/12)` ra `16/12..18/12`.
    - `info(10/12,14/12)` ra `null`.
    - `stageAllowed(12/12, info(10/12,20/12), today, saved=12/12)` cho phép, còn khi `saved=null` thì từ chối.
  - `takenRangeNullBeforeStart`:
    - `info(10/12,20/12)` ra `10/12..15/12`.
    - `info(01/12,05/12)` ra `01/12..05/12`.
    - `info(16/12,18/12)` ra `null`.
  - `pickerMillisRoundTrip`:
    - Với d = 15/12/2026: `fromPickerMillis(toPickerMillis(d)) == d`.
    - `toPickerMillis(d) % 86_400_000L == 0L`.
    - `fromPickerMillis(toPickerMillis(d) + 23*3_600_000L) == d`.
- [ ] **Step 2:** `./gradlew :app:testDebugUnitTest --tests '*TripDateRulesTest*'`. Kỳ vọng: không biên dịch được (chưa có TripDateRules).
- [ ] **Step 3:** Viết `TripDateRules`, đổi mili-giây theo `ZoneOffset.UTC`.
- [ ] **Step 4:** Chạy lại lệnh ở Step 2. Kỳ vọng: PASS 7 test.

### Task 2: Ảnh bìa ở danh sách (dữ liệu + ViewModel)

**Files:**
- Modify: `app/src/main/java/vn/nhom2/lokap/domain/collab/TripModels.kt`
- Modify: `app/src/main/java/vn/nhom2/lokap/data/collab/FirestoreTripRepository.kt`
- Modify: `app/src/main/java/vn/nhom2/lokap/feature/trip/TripViewModel.kt`
- Modify: `app/src/test/java/vn/nhom2/lokap/collab/FakeTripRepository.kt`
- Test: `app/src/test/java/vn/nhom2/lokap/collab/TripViewModelTest.kt`

**Interfaces:**
- Produces:
  - `TripHome(…, val covers: Map<String, String> = emptyMap())`, với khoá là tripId và giá trị là previewUrl.
  - `suspend fun TripRepository.covers(uid: String, trips: List<String>): Map<String, String> = emptyMap()`.
  - Fake có thêm `var homeResult: TripHome`, `var coverResult: Map<String,String>`, `var coverError: Exception?`.

- [ ] **Step 1: Viết test**
  - `listShowsCoversAfterLoading`:
    - Cho `homeResult` có album `a` và `b`, `coverResult = mapOf("a" to "https://res.cloudinary.com/x/a.jpg")`, rồi gọi `vm.load()`.
    - Kỳ vọng `home.albums.size == 2` và `home.covers == coverResult`.
  - `coverFailureKeepsList`:
    - Cho `coverError = IOException("mất mạng")`.
    - Kỳ vọng `home.albums.size == 2`, `home.covers` rỗng, `notice == null`.
- [ ] **Step 2:** Chạy `--tests '*TripViewModelTest*'`. Kỳ vọng: không biên dịch được.
- [ ] **Step 3: Phần ViewModel và Fake**
  - Fake trả về `homeResult`, `coverResult`, `coverError`.
  - `load()` hiện danh sách trước. Lúc đó giữ ảnh bìa cũ của các album còn trong danh sách.
  - Sau đó gọi `covers()`. Lỗi thì bỏ qua và không đặt `notice`, riêng `CancellationException` thì ném lại.
- [ ] **Step 4: Phần Firestore `covers`**
  - Các album chạy song song. Với mỗi album:
    - Đọc `members.whereEqualTo("active",true)`.
    - Với mỗi `joinId`, gọi `tenures/{joinId}/photos.whereEqualTo("state","active").orderBy("submittedAt",DESC).limit(1)` trong `ifAllowed`.
    - Lấy `previewUrl` của ảnh có `submittedAt` lớn nhất.
  - Một album lỗi thì bỏ qua album đó.
- [ ] **Step 5:** Chạy lại `--tests '*TripViewModelTest*'`. Kỳ vọng: PASS, kể cả các test cũ.

### Task 3: Ô ngày dạng lịch

**Files:**
- Create: `app/src/main/java/vn/nhom2/lokap/feature/trip/TripDatePicker.kt`
- Modify: `TripScreens.kt` (`AlbumForm`, `StageForm`; ẩn ô Múi giờ)
- Modify: `TripAlbumScreen.kt` (ô Ngày chụp trong `Contribution`)
- Remove: `DateField`, `slashedDate`, và test `digitsGetSlashes` trong `TripDatesTest`
- Test: `app/src/androidTest/java/vn/nhom2/lokap/collab/TripDatePickerUiTest.kt`

**Interfaces:**
- Consumes: `TripDateRules` (Task 1).
- Produces:
  ```kotlin
  @Composable internal fun DatePickField(label: String, day: LocalDate?, allowed: (LocalDate) -> Boolean,
      opensAt: LocalDate, onPick: (LocalDate) -> Unit, modifier: Modifier = Modifier, onClear: (() -> Unit)? = null)
  ```
  - Ô có viền, icon `CalendarMonth` ở đầu. Chưa có ngày thì hiện "Chọn ngày".
  - Bấm vào thì mở `DatePickerDialog`: `showModeToggle = false`, `SelectableDates` lấy từ `allowed`, nút "Chọn" và "Huỷ".
  - Có `onClear` thì hiện thêm nút xoá (`Close`, "Xoá ngày").

- [ ] **Step 1: Viết test `pastDaysCannotBePicked`**
  - Dựng `DatePickField("Từ ngày", null, { it >= 15/12/2026 }, 15/12/2026, { picked = it })`, rồi bấm vào ô "Từ ngày".
  - Ngày 14 (`hasText("14") and hasClickAction()`) phải ở trạng thái không bấm được (`assertIsNotEnabled`).
  - Bấm ngày "16" rồi bấm "Chọn": kỳ vọng `picked == 16/12/2026`.
- [ ] **Step 2:** `./gradlew :app:compileDebugAndroidTestKotlin`. Kỳ vọng: lỗi biên dịch (chưa có DatePickField).
- [ ] **Step 3:** Viết `DatePickField`. Khoảng năm cho chọn: từ năm nhỏ hơn giữa `day` và `opensAt`, tới `opensAt.year + 5`.
- [ ] **Step 4: Thay các ô ngày, `today = LocalDate.now(ZoneId.of(zone))`**
  - **AlbumForm:**
    - "Từ ngày" dùng `startAllowed`, "Đến ngày" dùng `endAllowed`.
    - Chọn ngày bắt đầu sau ngày kết thúc thì ngày kết thúc tự đổi bằng ngày bắt đầu.
    - Album mới mặc định hôm nay đến hôm nay.
    - Ẩn ô Múi giờ, vẫn giữ giá trị đã lưu.
  - **StageForm:**
    - Dùng `stageAllowed`. Chặng mới mặc định `stageRange.start`.
    - Thêm chặng mới mà `stageRange == null` thì hiện "Album đã qua ngày kết thúc" và khoá nút Xác nhận.
  - **Contribution:**
    - "Ngày chụp" chỉ cho chọn trong `takenRange`, có nút xoá.
    - `takenRange == null` thì ẩn ô này.
- [ ] **Step 5:** `./gradlew :app:testDebugUnitTest --rerun :app:compileDebugAndroidTestKotlin`. Kỳ vọng: BUILD SUCCESSFUL. Test trên máy chạy ở Task 6.

### Task 4: Thành phần dùng chung + danh sách album + màn lời mời

**Files:**
- Create: `app/src/main/java/vn/nhom2/lokap/feature/trip/TripVisuals.kt`
- Modify: `TripScreens.kt` (`TripList`, màn lời mời; `TripList` đổi thành `internal`)
- Modify: `TripAlbumScreen.kt` (chuyển `PrivateImage` sang `TripVisuals.kt`)
- Test: `app/src/androidTest/java/vn/nhom2/lokap/collab/TripListUiTest.kt`

**Interfaces:**
- Consumes: `TripStatus` và `TripDateRules.status` (Task 1), `TripHome.covers` (Task 2).
- Produces (tất cả `internal`):
  - `PrivateImage(path, modifier, thumbnail = false)`.
  - `CoverImage(url: String?, modifier, thumbnail: Boolean)`. Chưa có url thì vẽ nền chuyển màu primarySoft → accentLilac, giữa có icon `PhotoLibrary`.
  - `StatusPill(status: TripStatus, modifier)`: nhãn "Sắp tới", "Đang đi" hoặc "Đã xong", nền tối mờ (dùng được khi đè lên ảnh).
  - `IconBadge(icon: ImageVector, modifier)`: vòng tròn 40dp nền primarySoft, icon 24dp màu onPrimarySoft.
  - `ActionTile(icon, label, onClick, modifier, primary = false, enabled = true)`: ô bo 14dp, icon ở trên, chữ ở dưới, không đặt chiều cao cố định.
  - `RoleChip(role: String)` và `roleIcon(role)`: owner dùng `Star`, editor dùng `EditNote`, người góp dùng `AddAPhoto`.
  - `InitialAvatar(name: String, modifier)`: avatar tròn 44dp, chữ cái đầu của tên.

- [ ] **Step 1: Viết test `albumCardShowsCoverTitleDatesStatus`**
  - Dựng `TripList` có 1 album "Đà Lạt", từ ngày mai đến 3 ngày sau, không có ảnh bìa, `choosing = false`.
  - Kỳ vọng hiện: "Đà Lạt", khoảng ngày lấy từ `TripDates.range`, "Sắp tới", "Tạo album", "Quét mã".
- [ ] **Step 2:** `compileDebugAndroidTestKotlin`. Kỳ vọng: lỗi (TripList còn `private`, chưa có thành phần mới).
- [ ] **Step 3: Dựng giao diện**
  - `TripList`:
    - Hàng 2 `ActionTile`: "Tạo album" nổi bật, "Quét mã".
    - Thẻ lời mời: `IconBadge(Mail)` + "Lời mời vào album" + nút "Tham gia".
    - Thẻ album: `CoverImage` 16:9 có `StatusPill` ở góc trên trái. Bên dưới là tên (in đậm, 1 dòng), icon lịch kèm khoảng ngày, và `ChevronRight`.
    - Danh sách rỗng thì dùng `EmptyState("Chưa có album chung")`.
  - Màn lời mời: thẻ giữa màn gồm `IconBadge(GroupAdd)`, "Lời mời vào album chung", "Mời lúc …" kèm icon `Schedule`, và `PinkButton` "Tham gia".
- [ ] **Step 4:** `./gradlew :app:testDebugUnitTest --rerun :app:compileDebugAndroidTestKotlin`. Kỳ vọng: BUILD SUCCESSFUL.

### Task 5: Màn trong album + Thành viên + Ảnh

**Files:**
- Modify: `app/src/main/java/vn/nhom2/lokap/feature/trip/TripAlbumScreen.kt`
- Create: `app/src/main/java/vn/nhom2/lokap/feature/trip/TripMembersScreen.kt` (chuyển `Members` sang và làm lại)
- Test: `app/src/androidTest/java/vn/nhom2/lokap/collab/AlbumContentUiTest.kt`

**Interfaces:**
- Consumes: toàn bộ Task 3 và Task 4.

- [ ] **Step 1: Viết test `ownerSeesAllActionsContributorDoesNot`**
  - Chủ album thấy đủ: "Góp ảnh", "Chụp", "Thành viên", "Thêm chặng", và contentDescription "Sửa album".
  - Người góp không có "Thêm chặng" và "Sửa album" (`assertDoesNotExist`).
- [ ] **Step 2:** `compileDebugAndroidTestKotlin`. Kỳ vọng: test chưa đúng với giao diện cũ.
- [ ] **Step 3: Dựng `AlbumContent`**
  - Đầu album: `CoverImage(photos.firstOrNull()?.url)` 16:9, góc trên trái có `StatusPill`. Chủ album có thêm nút tròn "Sửa album" ở góc trên phải.
  - Thẻ thông tin:
    - Hàng trên: icon lịch + khoảng ngày, kèm `RoleChip`.
    - Hàng dưới: ảnh / người / chặng, mỗi mục có icon `PhotoLibrary`, `Group`, `Flag`.
  - Hàng `ActionTile`: Góp ảnh (nổi bật), Chụp, Thành viên, và "Thêm chặng" nếu `canEdit`.
  - Đầu chặng: `IconBadge(Flag)`, tên, ngày kèm icon lịch, địa điểm kèm icon `Place`, nút sửa.
  - Ô ảnh: bo 12dp, tên người gửi căn giữa trên nền tối ở đáy ảnh.
  - Album chưa có ảnh: `EmptyState("Chưa có ảnh")`.
  - "Xem thêm" là nút viền có icon `ExpandMore`.
  - Chế độ `choosing` giữ hành vi cũ: chỉ có tên album + phần góp ảnh.
- [ ] **Step 4: Phần góp ảnh, ảnh và thành viên**
  - **Góp ảnh:** đặt trong thẻ.
    - Mỗi ảnh đã chọn là một hàng có ảnh nhỏ 56dp, nút "Đưa lên" và "Bỏ ảnh".
    - Nút chọn chặng có icon `Flag`.
    - Ô Ngày chụp dùng `DatePickField`.
    - Nút gửi là `PinkButton` icon `Send`, chữ "Gửi N ảnh · M người".
  - **Hộp thoại ảnh:** các dòng có icon `Schedule` và `PhotoCamera`. Nút "Rút ảnh" màu lỗi.
  - **Thành viên:**
    - Đầu màn: nút ArrowBack "Về album", chữ "Thành viên" và số người.
    - Thẻ mời (chỉ chủ album): ô tên có icon `AlternateEmail`, nút `Send` "Mời", nút tonal `QrCode` "Tạo mã QR", mã QR nằm trong khung trắng kèm nút "Ẩn mã".
    - Yêu cầu cũ: `InitialAvatar`, nút `Check` "Duyệt" và `Close` "Từ chối".
    - Mỗi thành viên: `InitialAvatar`, tên, `RoleChip`, "Vào …", menu vai trò hoặc nút "Rời nhóm" có icon `Logout`.
- [ ] **Step 5:** `./gradlew :app:testDebugUnitTest --rerun :app:compileDebugAndroidTestKotlin`. Kỳ vọng: BUILD SUCCESSFUL.

### Task 6: Build, cài 2 máy, chạy test trên máy thật

- [ ] **Step 1: Build**
  - `./gradlew :app:testDebugUnitTest --rerun :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease`.
  - Kỳ vọng: BUILD SUCCESSFUL, unit test ≥ 669 + 9 cái mới, 0 lỗi.
- [ ] **Step 2: Honor (bản debug)**
  - Cài đè giữ dữ liệu: `install -r` cả app-debug lẫn androidTest.
  - Chạy: `am instrument -w -e class vn.nhom2.lokap.collab.TripDatePickerUiTest,vn.nhom2.lokap.collab.TripListUiTest,vn.nhom2.lokap.collab.AlbumContentUiTest,vn.nhom2.lokap.FeedEmptyPullUiTest vn.nhom2.lokap.test/androidx.test.runner.AndroidJUnitRunner`.
  - Kỳ vọng: `OK (5 tests)`. Sau đó gỡ riêng `vn.nhom2.lokap.test`.
- [ ] **Step 3: Samsung (bản release):** `install-multiple -r app-release.apk app-release.dm`. Kỳ vọng: Success, `firstInstallTime` không đổi.
- [ ] **Step 4: Chụp màn hình** danh sách, trong album, form có lịch, thành viên trên cả 2 máy. Lưu vào `docs/screenshots/2026-12-15-album-anh-bia/`.

### Task 7: Test qua lại 2 máy (dữ liệu thật, production)

- [ ] Kết bạn giữa tài khoản trên Samsung và @thuan, nếu hai bên chưa là bạn.
- [ ] Tin nhắn:
  - Honor gửi "hello 1", Samsung gửi "hello 2".
  - Hai bên đều thấy tin. Có thông báo đẩy, kiểm bằng `dumpsys notification` chứ không chụp thanh thông báo.
- [ ] Bài ảnh:
  - Honor chụp và gửi cho bạn bè. Tab Bạn bè trên Samsung tự hiện bài mà không phải khởi động lại app.
  - Samsung thả cảm xúc, Honor thấy.
- [ ] Album:
  - Honor tạo album bằng lịch. Ngày hôm qua phải không bấm được.
  - Honor mời Samsung bằng @tên. Samsung bấm "Tham gia" thì vào thẳng.
  - Samsung chụp và góp ảnh. Honor thấy ảnh, và ảnh bìa ở danh sách đổi thành ảnh này.
  - Honor thêm chặng bằng lịch, Samsung thấy chặng mới.
- [ ] Ghi lại dữ liệu test đã tạo để báo người dùng.
