# Nhóm 15: Luyện nói, Luyện viết (Cambridge, IELTS, TOEIC)

> Lập 25/12/2026. Chủ dự án duyệt hướng làm 25/12. Mockup: `docs/design/v9/80`, `81`, `82`, duyệt 25/12. Cập nhật phạm vi ngày 30/12/2026: bỏ P7 theo yêu cầu chủ dự án; các lát P1–P6 và P8 đã ghi nhận hoàn thành.

## Đã chốt với chủ dự án (cập nhật 30/12)

- Làm Viết và Nói song song. IELTS và TOEIC mỗi hệ có cả Nói và Viết.
- Đề do trung tâm soạn từ mẫu; AI soạn giúp đề không có hình; Không yêu cầu Moov hoàn thiện bộ đề mẫu P7.
- Viết Cambridge: em bấm AI chấm, điểm ước lượng. Viết IELTS, TOEIC trong đề thi: AI tự chấm sau khi nộp; giáo viên duyệt hoặc sửa trước khi công bố điểm chính thức.
- Nói tự do đã có AI chấm; điểm luyện tập là điểm tham khảo, không tính vào điểm hay tiến độ.
- Lưu ghi âm bài thi Nói 30 ngày: làm sau, khi đã sửa chính sách và có đồng ý của phụ huynh. Trước đó phần Nói chỉ có ở bài luyện.
- Flyer chỉ là mẫu bố cục. Không chép đề hay hình của Flyer, Cambridge, IELTS, ETS.

## Cập nhật đã chốt 30/12/2026

- Nói tự do đã nối AI qua `SpeakingPracticeService` và `/api/moov-app/speaking/grade`. Việc dùng AI vẫn theo công tắc tính năng và quyền phụ huynh.
- Viết IELTS/TOEIC: AI chấm sau khi học sinh nộp đề, giáo viên duyệt hoặc sửa trước khi lưu điểm chính thức. Không chờ nghiệm thu để triển khai luồng giáo viên duyệt này. Điểm AI chưa duyệt không công bố thành điểm chính thức.
- Code đã có luồng này: `ExamAutoGrader` nhận `ExamSubmitted` sau commit, gọi `WritingDraftService` cho bài viết có hướng dẫn chấm; màn `GradingView` nhận kết quả AI. Cần bật `ai.writing_grade_enabled`, quyền phụ huynh và còn lượt chấm của trung tâm. Nếu hàng đợi đầy hoặc API khởi động lại, giáo viên có thể bấm chấm tại màn chấm bài.
- Công tắc `ai.writing_practice_ielts_toeic_enabled` dành cho chấm tham khảo trực tiếp trong bài học thường, khác luồng đề thi có giáo viên duyệt trên.
- P7 được bỏ khỏi phạm vi theo yêu cầu chủ dự án ngày 30/12. Giữ nội dung đã soạn trong `docs/de-mau/` để tham khảo, không tiếp tục làm 42 hình, duyệt hay nạp bộ đề này. Chưa xác minh cấu hình hay bản triển khai production trong lần cập nhật này.

## Hiện trạng ngày 25/12 (lịch sử)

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
- Loại bài mới `TALK`: `{taskType, prompt, info?, cues?, prepSeconds, talkSeconds}`. `taskType` theo hợp đồng 4.3 (`IELTS_PART_1`, `TOEIC_S_DESCRIBE_PICTURE`...). Điểm AI chỉ để tham khảo, không tính vào điểm hay tiến độ.
- Bản ghi chỉ ở bộ nhớ trình duyệt. Nộp tiến độ gửi `{"done": true, "seconds": n}`. Khi em yêu cầu AI chấm, âm thanh được gửi tới máy chấm qua endpoint riêng; không lưu âm thanh phía máy chủ.
- Chỉ có trong bài học thường; lúc xuất bản từ chối `TALK` trong đề thi.
- AI chấm qua `POST /api/student/courses/{c}/activities/{a}/speaking-grade`, gọi `/api/moov-app/speaking/grade`; vẫn dùng loại bài `TALK`.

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
| P7 | Mỗi mẫu 2 đề, tự viết (`docs/de-mau/`) | Bỏ khỏi phạm vi ngày 30/12 theo yêu cầu chủ dự án; giữ bản soạn 26/12 để tham khảo, chưa nạp |
| P8 | e2e máy tính và điện thoại, `AGENTS.md`, `gen:api` | Xong 26/12 |

Thứ tự tích hợp ban đầu (lịch sử):

- Nhánh giao diện học sinh (Nhóm 14, V169) vào trước. Nhóm này dùng V170 đến V172; lên prod trước V169 thì Flyway từ chối V169.
- Api và màn chấm mới (P6) phải lên CÙNG LÚC: màn chấm hiện tại gửi `{score}`, bài có bộ tiêu chí sẽ bị 400 `GRADE_INVALID`.
- Đề đang có rubric mà lệch thang sẽ bị 409 `EXAM_CONFIG_MISMATCH` ở lần xuất bản kế tiếp; bản đã xuất bản vẫn thi và chấm như cũ.

## Điều phải giữ

- Học sinh không nhận `aiGuide`, cờ cảnh báo hay điểm AI nháp.
- Màn nào cũng ghi rõ điểm AI là ước lượng.
- Phòng nói phải báo em biết bản ghi mất khi rời trang.
- Câu đọc to CÓ gửi tới máy chấm (không lưu lại). Nói tự do cũng gửi âm thanh khi em bấm AI chấm. Chỉ ghi "Bản ghi chỉ ở máy em" cho thao tác ghi âm/nghe lại chưa gửi chấm; thông báo rõ việc gửi âm thanh khi dùng AI.
- Nút nộp bài không bao giờ là nút chính khi em chưa viết đủ; bấm nộp lúc thiếu chữ thì hỏi lại.
