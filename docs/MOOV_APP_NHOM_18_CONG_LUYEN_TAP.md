# Nhóm 18: Cổng Luyện tập (Nghe, Nói, Đọc, Viết, Ôn câu sai, Thử thách hôm nay)

Chủ dự án duyệt plan 29/12/2026. Nhánh `feat/practice-hub`, worktree `.worktrees/moov-app-practice-hub`.

## Tiến độ

| Lát | Nội dung | Trạng thái |
|---|---|---|
| L0 | Mockup `docs/design/v12/`, icon, đếm bài Nghe và Đọc đang có | Đã duyệt mockup, còn thiếu số liệu production |
| L1 | api: phân loại 4 kỹ năng, danh sách bài, số liệu trang tổng | Đã thêm API, còn thiếu tiếp tục và điểm đề Nghe/Đọc |
| L2 | web: trang `/practice`, trang từng kỹ năng, `?only=`, lối vào | Đã có cổng và lọc kỹ năng, còn thiếu cấu hình bố cục và lọc khóa |
| L3 | api, web: Ôn câu sai | Đã có lượt ôn, còn thiếu kiểm thử tích hợp và tải gộp |
| L4 | api, web: Thử thách hôm nay (migration dự kiến V188) | Đã có V188 và nhiệm vụ, còn thiếu kiểm thử đồng thời và thay bài |
| L5 | e2e cả nhóm, 6 ngôn ngữ, `gen:api`, `AGENTS.md` | Đang kiểm tra, còn gen:api và E2E |

## Bối cảnh

Chủ dự án hỏi 29/12/2026: Luyện nói, Luyện viết lấy bài từ đâu, có cổng ôn luyện và luyện nghe chưa, có cách nào hay hơn (tham khảo Flyer).

Đã đối chiếu code `origin/main` `93f31622`:

| Câu hỏi | Trả lời |
|---|---|
| Nguồn bài Luyện nói, Luyện viết | Đúng là từ khoá: mọi bài học hoặc đề thi có bài tập nói/viết trong khoá CÒN HẠN của em (`PracticeService.list`). Có hệ thi thì vào tab IELTS, TOEIC...; không thì vào "Bài trong khoá học" |
| Luyện nghe | Chưa có cổng. Loại bài `LISTENING` và trình phát đã có (V177), nhưng `/practice/listening` báo không tìm thấy |
| Ôn luyện | Chưa có cổng chung. Chỉ có ôn từ hay sai ở Sổ tay và xem lại từng bài học |

Vấn đề tìm thấy thêm:
1. **"Làm đề này" mở CẢ bài học** (lý thuyết, trắc nghiệm...), không riêng phần nói. Chỉ bài có câu nói tự do (`TALK`) mới vào phòng nói riêng.
2. Bài học thường bị gọi là "Đề 1, Đề 2", 41 bài trải 7 trang, bài chưa học tới lẫn với bài đã học.
3. Trang chủ không có lối vào luyện tập. Điện thoại phải vào mục Em.

## Đã chốt (29/12)

- Gộp thành 1 ô **Luyện tập** trên HUD, thay 2 ô Luyện nói và Luyện viết.
- Làm cả 4 phần: Luyện nghe, Luyện đọc, Ôn câu sai, Thử thách hôm nay.
- Đề nghe lấy từ khoá trước. Mẫu đề Nghe để đợt sau.

## Lấy gì từ Flyer, hơn ở đâu

- Lấy: lọc theo kỹ năng và chứng chỉ, bài ngắn 5 đến 10 phút, thử thách mỗi ngày.
- Hơn: trang trợ giúp Flyer chỉ mô tả ôn từ **phát âm** sai, không thấy ôn lại **câu làm sai**. Mình đã lưu sẵn điểm từng bài tập (`activity_progress.best_fraction`), nên làm được mà không cần thêm bảng.
- Chỉ mượn bố cục. Không chép hình hay đề của Flyer.

## Thiết kế

### Trang `/practice`
- Trên cùng: thẻ **Thử thách hôm nay** (tiến độ x/5, thưởng năng lượng), nút "Làm tiếp" nếu có bài đang dở.
- Dưới: thẻ Nghe, Nói, Đọc, Viết (đã làm x/y), Ôn câu sai (số bài cần ôn), Từ vựng (dẫn `/vocab`; ẩn khi trung tâm ẩn `vocab`).
- Kỹ năng không có bài nào thì ẩn thẻ. Trung tâm dạy lập trình chỉ thấy Ôn câu sai và Thử thách.
- Lối vào: ô HUD, khối mới `practice` ở trang chủ, 1 dòng ở mục Em (thay 2 dòng cũ), và lựa chọn `practice` cho thanh dưới điện thoại (mặc định thanh dưới không đổi).

### Trang từng kỹ năng `/practice/{listening,speaking,reading,writing}`
- Dùng lại `PracticeScreen`, `PracticeCard`; 2 tab thành 4 tab. Link cũ giữ nguyên.
- Bài học thường ghi "Bài n"; chỉ đề thi hoặc bài có hệ thi mới ghi "Đề n".
- "Bài trong khoá học": bài đã học xếp trước, bài chưa học tới nằm dưới, không khoá. Từ 2 khoá trở lên thì có lọc theo khoá.
- Bấm vào mở `/courses/{c}/lessons/{l}?only=LISTENING`: chỉ làm bài tập của kỹ năng đó, làm xong quay về trang luyện. Đề thi vẫn mở nguyên đề.

### Phân loại kỹ năng (một chỗ, phía api)
- `SPEAKING`, `TALK` là Nói. `WRITING` là Viết. `LISTENING` là Nghe.
- `PASSAGE` hoặc `MCQ` có khối âm thanh trong đề là Nghe. `PASSAGE` không có âm thanh là Đọc.
- Loại khác không thuộc kỹ năng nào, chỉ vào Ôn câu sai.

### Ôn câu sai
- Gồm bài tập đã làm, `best_fraction < 1`, còn trong bản xuất bản mới nhất, khoá còn hạn.
- Loại nhận: MCQ, FILL_BLANK, MATCH, ORDER, NUMERIC, DIALOGUE, PASSAGE, LISTENING. Bỏ bài nói (chấm tốn Kim cương) và bài lập trình (dài).
- **Bỏ bài thuộc đề thi**: đề có luật riêng về lộ đáp án, mà `activity_progress` có ghi cả câu của đề.
- Mỗi lượt 10 bài, lâu chưa ôn nhất trước. Đúng hết thì ra khỏi danh sách, sai thì xuống cuối.
- XP giữ luật hiện có: chỉ cộng phần điểm tăng thêm, nên không cày được.

### Thử thách hôm nay
- Mỗi ngày 5 bài (theo `target` của nhiệm vụ): tối đa 3 câu sai lâu chưa ôn, còn lại lấy từ kỹ năng em ít làm nhất, chỉ trong bài học em đã mở.
- Server chọn một lần rồi lưu, đổi máy vẫn cùng bộ. Bài bị gỡ khỏi khoá giữa ngày thì thay bài khác.
- Tính là nhiệm vụ thứ 5 trong Nhiệm vụ hôm nay, đề xuất thưởng 20 năng lượng. Nộp là tính, đúng hay sai đều được. Moov admin sửa được số bài, mức thưởng, bật tắt.
- Chưa đủ 5 bài để chọn thì ẩn cả thẻ lẫn nhiệm vụ.

## Lát làm

### L0. Mockup và kiểm dữ liệu (chờ duyệt rồi mới code)
- `docs/design/v12/`: trang `/practice`, trang Luyện nghe, màn làm lượt ôn và màn kết quả; mỗi màn có bản máy tính và điện thoại.
- Icon mới cùng kiểu 3D: `icon-practice`, `icon-listening`. Đọc dùng `badge-book` có sẵn.
- Đếm bài Nghe, Đọc trong các khoá đang bán (chỉ đọc). Nếu gần như chưa có bài nghe thì báo lại trước, vì trang sẽ trống. Thử đếm 29/12 bằng một câu quét mọi khoá trên prod thì quá 20 giây và bị ngắt, chưa có số: lần sau đếm từng khoá một.

### L1. Api: 4 kỹ năng
- Mới `content/PracticeSkills.java`: hàm thuần `of(type, content)`. Thêm `skill` vào `PublishedCourses.ActivityOutline`, tính lúc parse snapshot nên khoá cũ không cần xuất bản lại.
- `PracticeService`: `matches` và `score` đi theo kỹ năng thay vì tên loại; thêm `learned` (bài đã mở) vào `PracticeItem`. `PracticeController` nhận thêm `LISTENING`, `READING`.
- `GET /api/student/practice/summary`: số bài từng kỹ năng, bài đang dở, số câu sai, thử thách. Số câu SQL cố định.
- `PracticeSet.SKILLS` thêm `LISTENING`, `READING` để giáo viên gắn hệ thi. Cột là jsonb, không cần migration. Sửa kèm `ImportValidator`.

### L2. Web: cổng và trang kỹ năng
- `hub/`: mới `PracticeHubScreen`; sửa `GameHud`, `gameRoutes.ts` (`/practice` đứng SAU các đường dẫn con vì khớp theo tiền tố), `GameFrame` (trang con quay về `/practice`), `MeScreen`, `practiceTypes.ts`, `PracticeScreen`, `PracticeCard`.
- `LessonScreen`: đọc `?only=`, lọc `activities` trước khi đưa vào `LessonPlayer`. Giữ bài CONTENT chỉ có ảnh đứng ngay trước câu được chọn, vì đó là hình của câu. `LessonComplete` và nút về bản đồ có bản cho chế độ luyện. Màn xem lại cũng nhận `?only=`.
- Bố cục trung tâm: thêm khối `practice` và ô `practice` ở CẢ `AppLayouts.java`, `shared/appLayout.ts` và `cases.json`.
- `PracticeSetSetting.tsx`: 4 kỹ năng, hiện cả khi khoá chỉ có bài nghe hoặc đọc.

### L3. Ôn câu sai (api và web)
- Mới `PracticeReviewService`; `GET /api/student/practice/mistakes/session` trả tối đa 10 bài kèm `courseId`, `lessonId`, `language`.
- Endpoint này phát nội dung bài nên phải qua `StudyGate` và `StudentDevices.requireActive` như `LearningController.lesson`.
- `PublishedCourses`: thêm hàm phát theo danh sách id bài tập, dùng lại `ActivityDelivery` (bỏ đáp án, ký URL) và cách lấy nhiều khoá trong một câu của `outlines`.
- Web: `/practice/review` với `PracticeSession`, dùng lại `ActivityRunner`; nộp qua endpoint cũ `/courses/{c}/activities/{a}/attempts`.

### L4. Thử thách hôm nay (api và web)
- Migration **V190** (V188, V189 đã có trên `main`) (xem lại số trên `origin/main` ngay trước khi push): bảng `daily_challenges (student_id, center_id, day, activity_ids, done_ids)`, thêm `DAILY_CHALLENGE` vào `ck_daily_quests_kind`, seed nhiệm vụ `challenge-5`. `QuestProgressPurger` dọn luôn bảng mới.
- `Quests.Kind.DAILY_CHALLENGE`; ghi tiến độ trong transaction nộp bài bằng một câu `UPDATE ... RETURNING` rồi gọi `Quests.add`, nên gửi lại không bị đếm hai lần.
- Sửa điều kiện ẩn nhiệm vụ ở cả ba câu trong `Quests` (`board`, `claim`, kiểm tồn tại).
- Web: `/practice/daily` dùng lại `PracticeSession`; `questHref` dẫn vào đây; tên nhiệm vụ ở app học sinh và Moov admin. Đổi luôn nhiệm vụ Luyện nói sang `/practice/speaking` (đang dẫn về bản đồ).

### L5. Hoàn tất
- Chữ giao diện đủ 6 ngôn ngữ, `gen:api`, `AGENTS.md`, bảng Tiến độ ở đầu file này.
- Mỗi lát: chạy test, `/code-review`, sửa, commit. Không push `main` khi chưa được đồng ý, vì push là tự deploy.

## Kiểm tra

- **Api:** `PracticeIT` (4 kỹ năng, PASSAGE có và không có âm thanh, số câu SQL không tăng theo số khoá), test thuần cho `PracticeSkills`, `AppLayoutsTest`, `EnergyQuestsIT`. IT mới cho ôn câu sai: không lộ đáp án, không có câu của đề thi, khoá hết hạn không ra, không thấy bài của em khác. IT mới cho thử thách: cùng bộ khi gọi lại, nộp trùng chỉ đếm một lần, nhận thưởng một lần, thay bài bị gỡ.
- **E2E:** sửa `practice.spec.ts` (đang kiểm `/practice/listening` là 404) và `game-shell.spec.ts` (đang bấm ô Luyện nói). Thêm: vào Luyện nghe chỉ thấy bài nghe; làm sai, ôn lại đúng, bài biến mất; xong 5 bài thì nhận thưởng.
- **Nhìn tận mắt:** dev stack và Playwright chụp ở 375, 768, 1024, 1280, 1440px; so với mockup đã duyệt.
- Không chạy gradle và Playwright cùng lúc (máy thiếu RAM).

## Để đợt sau

- Mẫu đề Nghe cho từng hệ thi, kèm đề mẫu do Moov viết (cần giáo viên duyệt và credit giọng đọc).
- Giáo viên giao bài luyện cho lớp, có hạn nộp.
- Báo cáo kỹ năng yếu cho phụ huynh, lấy từ số liệu trang `/practice`.
- Ôn giãn cách: câu đã sửa đúng quay lại sau 3, 7, 21 ngày.
