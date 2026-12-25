# Nhóm 15: Luyện nói, Luyện viết (Cambridge, IELTS, TOEIC)

> Lập 25/12/2026. Chủ dự án duyệt hướng làm 25/12. Mockup: `docs/design/v9/80`, `81`, `82`, duyệt 25/12. Phần api (P1, P2, P3) viết xong 25/12, chưa lên `main`.

## Đã chốt với chủ dự án (25/12)

- Làm Viết và Nói song song. IELTS và TOEIC mỗi hệ có cả Nói và Viết.
- Đề do trung tâm soạn từ mẫu; AI soạn giúp đề không có hình; Moov làm sẵn 2 đề mẫu mỗi hệ.
- Viết Cambridge: em bấm AI chấm, điểm ước lượng. Viết IELTS, TOEIC: giáo viên chấm, AI chỉ chấm nháp, chưa hiện cho em tới khi máy chấm đạt nghiệm thu (hộp thư #4, #6).
- Nói tự do chưa có máy chấm: chỉ ghi âm và nghe lại trên máy em, không hiện điểm.
- Lưu ghi âm bài thi Nói 30 ngày: làm sau, khi đã sửa chính sách và có đồng ý của phụ huynh. Trước đó phần Nói chỉ có ở bài luyện.
- Flyer chỉ là mẫu bố cục. Không chép đề hay hình của Flyer, Cambridge, IELTS, ETS.

## Hiện trạng (đã đối chiếu code)

- ai-service `29319fe`: chỉ có `speaking/pronunciation` và `speaking/pronunciation/check`. Mỗi lần một câu, tối đa 200 ký tự và 15 giây. Đoạn đọc to TOEIC (45 giây) vì vậy phải chia thành từng câu.
- `ExamScoring`, `ExamGradingService`: một điểm cho mỗi bài viết. IELTS nhận band tổng, TOEIC Viết nhận 0 đến 200, đề không đặt thang nhận 0 đến 100.
- `WritingGuide` đã có đủ dạng đề IELTS, TOEIC, Cambridge.
- `PracticeService` chỉ liệt kê bài theo khoá, không biết hệ hay cấp.

## Thiết kế

**Chọn đề**
- `lessons.practice_set` (jsonb, tuỳ chọn): `{skill: WRITING|SPEAKING, system: MOVERS|FLYERS|KET|PET|IELTS|TOEIC, variant?}`. Mẫu đề tự đặt; giáo viên sửa được. Chụp vào snapshot (schema 18).
- `GET /api/student/practice` trả thêm `system`, `sections`, `state` (`NEW`, `DOING`, `WAITING`, `DONE`), `best`. Bài cũ không có `practice_set`: suy từ `WritingGuide.rubric`; không suy được thì vào nhóm "Bài trong khoá học". Số câu SQL vẫn cố định.

**Chấm theo tiêu chí**
- `exam_writing_grades.criteria` (jsonb, null với điểm cũ). Danh sách tiêu chí và điểm tối đa nằm MỘT chỗ ở `content.WritingRubrics`, web nhận qua api, không chép tay.
- Api tự tính điểm bài từ tiêu chí, không nhận tổng từ web. IELTS: trung bình 4 tiêu chí, làm tròn tới 0,5. Cambridge: quy về 100. TOEIC: điểm thô của câu.
- IELTS: giữ cách `ExamScoring` đang tính: làm tròn band từng Task tới 0,5, rồi (Task 1 + 2 × Task 2) : 3, làm tròn lần nữa. Cộng tay ra đúng số trên màn. Cách này có thể cao hơn 0,5 so với chỉ làm tròn một lần ở cuối (6,0 và 6,25 ra 6,5 thay vì 6,0): giáo viên IELTS xác nhận trước khi mở cho em.
- Thang mới `TOEIC_RAW` cho đề TOEIC Viết: tổng điểm thô trên 28, không quy ra 0 đến 200. `TOEIC_SCALED` giữ nguyên cho Nghe, Đọc.
- Bài viết có `rubric` IELTS mà đề chưa đặt thang: lúc xuất bản báo lỗi rõ, không để chấm nhầm 0 đến 100.

- Giáo viên chấm xong thì em nhận chuông: thêm loại `WRITING_GRADED` vào `ck_student_notifications_kind`, gửi một lần khi mọi bài viết của lần thi đã có điểm.
- IELTS Viết là MỘT phần 60 phút chứa cả hai Task để em quay lại sửa Task 1 được (hết giờ một phần là khoá phần đó). TOEIC Viết chia phần: câu 1–5 (8 phút), câu 6–7 (20 phút), câu 8 (30 phút).

**Nói tự do**
- Loại bài mới `TALK`: `{taskType, prompt, info?, cues?, prepSeconds, talkSeconds}`. `taskType` theo hợp đồng 4.3 (`IELTS_PART_1`, `TOEIC_S_DESCRIBE_PICTURE`...). Không tính điểm.
- Bản ghi chỉ ở bộ nhớ trình duyệt. Nộp gửi `{"done": true, "seconds": n}`, không gửi âm thanh.
- Chỉ có trong bài học thường; lúc xuất bản từ chối `TALK` trong đề thi.
- Khi có API 4.3: thêm chấm vào đúng loại bài này, không đổi nội dung đề đã soạn.

**Mẫu đề**
- `POST /api/admin/courses/{c}/modules/{m}/lessons/from-practice-template {template}`: tạo bài, các bài tập trống đúng số câu, giờ từng phần, thang điểm. Đề Viết IELTS, TOEIC là bài `EXAM`; đề Viết Cambridge và mọi đề Nói là bài học thường.
- Lúc xuất bản liệt kê chỗ còn thiếu (thiếu tranh, thiếu câu hỏi) theo từng câu.

## Lát làm

| Lát | Nội dung | Trạng thái |
|---|---|---|
| P1 | Api: `practice_set`, danh sách đề có hệ và trạng thái, mẫu đề Viết và Nói | Xong 25/12 |
| P2 | Api: chấm theo tiêu chí, `TOEIC_RAW` | Xong 25/12 |
| P3 | Api và web: loại bài `TALK` | Xong 26/12 |
| P4 | Web: trang chọn đề, phòng viết, kết quả viết | Xong 26/12 |
| P5 | Web: phòng nói, kết quả nói | Xong 26/12 |
| P6 | Web: màn chấm, tạo đề từ mẫu, AI soạn giúp | Xong 26/12 |
| P7 | Mỗi mẫu 2 đề, tự viết (`docs/de-mau/`) | Soạn xong 26/12; CHỜ giáo viên đọc lại và 42 hình, chưa nạp vào trung tâm nào |
| P8 | e2e máy tính và điện thoại, `AGENTS.md`, `gen:api` | Xong 26/12 |

Thứ tự lên `main`:

- Nhánh giao diện học sinh (Nhóm 14, V169) vào trước. Nhóm này dùng V170 đến V172; lên prod trước V169 thì Flyway từ chối V169.
- Api và màn chấm mới (P6) phải lên CÙNG LÚC: màn chấm hiện tại gửi `{score}`, bài có bộ tiêu chí sẽ bị 400 `GRADE_INVALID`.
- Đề đang có rubric mà lệch thang sẽ bị 409 `EXAM_CONFIG_MISMATCH` ở lần xuất bản kế tiếp; bản đã xuất bản vẫn thi và chấm như cũ.

## Điều phải giữ

- Học sinh không nhận `aiGuide`, cờ cảnh báo hay điểm AI nháp.
- Màn nào cũng ghi rõ điểm AI là ước lượng.
- Phòng nói phải báo em biết bản ghi mất khi rời trang.
- Câu đọc to CÓ gửi tới máy chấm (không lưu lại). Chỉ câu nói tự do mới được ghi "Bản ghi chỉ ở máy em". Không dùng chung một nhãn.
- Nút nộp bài không bao giờ là nút chính khi em chưa viết đủ; bấm nộp lúc thiếu chữ thì hỏi lại.
