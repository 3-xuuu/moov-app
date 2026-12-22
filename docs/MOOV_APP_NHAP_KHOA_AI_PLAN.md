# Nhập khoá do AI sinh vào Studio (T1 phía moov-app)

> Lập 21/12/2026. Nguồn: `moovpark-ai-service/docs/GIAO-VIEC-DEV-AI-2026-12-16.md` (việc T1 đến T12) và bản hợp đồng `T1-hop-dong-ban-nhap-khoa.md` (AI viết 18/12, cập nhật 21/12, BE ghi trả lời ngay dưới từng mục ở phần 4). Việc phía ai-service (course builder, kiểm chéo, dựng ảnh) KHÔNG nằm ở đây; plan này chỉ lo phần moov-app nhận và dựng khoá.

## Mục tiêu

ai-service xuất một bản nháp khoá JSON đủ cấu trúc như 2 khoá mẫu (Scratch 3.0, ScratchJr). moov-app nhập trọn bản nháp đó, trong MỘT lần, thành khoá NHÁP của trung tâm. Khoá làm tay sau này cũng nhập qua đường này (bỏ các script Python `nhap/`). Không có bộ chuyển đổi, không gọi từng API nhỏ.

## Đã chốt (21/12)

| Điều | Chốt |
|---|---|
| Họp | Không họp. Chốt qua file T1, mỗi bên ghi dưới từng mục. |
| Ngôn ngữ | Chỉ `vi` và `en`. DB giữ ràng buộc hiện tại. T12 chỉ dịch vi ↔ en. |
| Điểm đề chứng chỉ | Giữ máy chấm: 40% lý thuyết + 60% thực hành (`exam.practical_weight`). Không làm phần người chấm. |
| Nhập lại cùng khoá | Luôn tạo khoá nháp MỚI, không ghi đè. `draftId` là khoá idempotency (`course_imports`). |
| Ghi chú giáo viên, mã bài, "dạy ở bài"... | Thêm cột trong moov-app, không phát cho học sinh: `lessons.teacher_note`, `activities.meta`. |
| Môn STEAM | Dùng `GENERAL`. |
| Ảnh theo ngôn ngữ | moov-app lưu `render_spec` và `locale` của media (để sau tự vẽ khối từ DSL). |
| Bàn giao file | moov-app KÉO từng file từ ai-service theo `sha256`, gọi thẳng `MediaService` (không qua `MediaController`, không dính hạn mức 60/30 file mỗi giờ). |
| Kiểm lỗi | `dryRun=true` gom MỌI lỗi theo `path`, trả trong `details` của ProblemDetail. |
| Kiểm chéo (T11) | Bật mặc định, model `deepseek-v4.1-flash`: việc của ai-service. |

## Điều kiện từ hợp đồng

- Bản nháp là siêu tập của `StudioDrafts.CourseDraft`. Mọi trường hiện có giữ tên và nghĩa; trường mới đều tuỳ chọn, nên bản nháp của `fromCourseJob` vẫn hợp lệ.
- `content` của Activity đúng `ActivityContent` (codec STRICT, không nhận trường lạ). Thẻ bốc `tag`, `meta`, `teacherNote` nằm NGOÀI `content`.
- Id media tạm `"frame:<id>"` do bộ nhập thay bằng UUID thật TRƯỚC khi gọi codec.
- Thứ tự dựng một bài học EXAM (T1 mục 2.4): `addLesson` → đặt `role + rules + sections` bằng `ExamConfigService.put` (chưa có `draw`) → `createBatch` → đặt `draw` (ghép `tag` với id vừa tạo) → `capstone` → chạy kiểm luật xuất bản. Vai trò `CERT` phải có TRƯỚC khi thêm bài dự án (`ActivityService.checkExamRules`); `CourseBuilder` hiện ghi vai trò sau nên CERT có thực hành lỗi.
- Trần áp dụng cho đường nhập mới: chương 50, bài học 100 mỗi chương, bài tập 50 mỗi bài học, 500 mỗi khoá, 32.000 ký tự mỗi Activity. KHÔNG dùng `ai.studio_course_max_activities` (100) và trần 60 bài học mỗi lượt của `CourseBuilder`. Cỡ dự kiến: S3 ≈ 300 bài tập, Jr ≈ 36 bài học; CERT Jr đúng 50 câu (không còn dư).
- Khoá chỉ vào dưới dạng NHÁP; vẫn đi qua `CourseService`, `CourseTreeService`, `ActivityService` để hạn mức, codec và kiểm media đều chạy.

## Lát việc

Mỗi lát: api trước, test (kể cả test "trung tâm A không đọc, ghi được của B"), `/code-review`, sửa hết, chạy lại test, commit, KHÔNG push. Push main là deploy (tránh 17h–22h giờ Việt Nam, hỏi chủ dự án trước). Ghi tiến độ ở bảng cuối file này.

### I0. Chốt hợp đồng với AI (không code)
- Gửi bản T1 đã ghi trả lời, đợi AI phản đối hay đồng ý. Chưa có ý kiến trái thì coi như chốt.
- Hỏi AI hai điều còn mở: (1) ai khởi động việc nhập (giáo viên bấm "Nhập" trên Studio rồi moov-app kéo, hay ai-service gọi `POST` có khoá dịch vụ); (2) ai-service cung cấp endpoint tải file `GET .../media/{sha256}` và giữ file bao lâu (đề nghị ≥ 24 giờ).

### I1. Migration nền (số kế tiếp sau V140)
- `course_imports(center_id, draft_id, course_id, created_at)`, UNIQUE `(center_id, draft_id)`.
- Cho phép `'AI'` ở `ck_media_assets_source`; cột `media_assets.render_spec jsonb`, `media_assets.locale varchar` (hai cột mới KHÔNG phát cho học sinh).
- `lessons.teacher_note text`, `activities.meta jsonb`; kiểm kích thước, không vào snapshot xuất bản cho học sinh, không đi qua API học sinh.
- Cập nhật entity, mục "Module" trong `AGENTS.md` (module `content`), `schema.d.ts` nếu API đổi.

### I2. Schema bản nháp và `dryRun`
> Đã làm (21/12), lệch plan ở ba điểm có chủ ý: (1) kiểu bản nháp nằm ở lớp mới `CourseImports` thay vì nhét thêm trường vào `CourseDraft`/`LessonDraft`/`ActivityDraft` (ba record đó còn dùng cho đường AI cũ, giữ nguyên chữ ký); (2) TRƯỜNG LẠ là lỗi `UNKNOWN_FIELD` (bỏ qua lặng lẽ thì mất thông tin mà không ai biết); (3) `ExamConfigService.validate` và `checkExamConfigs` dừng ở lỗi đầu của chúng nên mỗi đề báo tối đa hai lỗi (`exam` và `EXAM_CONFIG_MISMATCH`), mọi lỗi khác thì gom đủ. Việc kiểm media chỉ trong phạm vi bản nháp (id, loại, locale, sha256 xung đột); `sha256`/`bytes` thật đối chiếu ở I3.
- Mở rộng `StudioDrafts` (siêu tập của `CourseDraft`): `schemaVersion`, `draftId`, `media[]`, `strings`, `LessonDraft.capstone/exam/teacherNote`, `ActivityDraft.tag/meta`.
- `ExamRulesDraft` đủ `ExamRuleSet`, gồm `requiresMock`, `minLessonsDone` (hiện bộ dựng gán cứng `null, false`).
- Bộ kiểm gom MỌI lỗi (không dừng ở lỗi đầu): codec, giới hạn đếm và cỡ, luật EXAM (rules, sections, draw), capstone, luật xuất bản (`CoursePublishService`), id `frame:` không có trong `media[]`. Môn chỉ GỢI Ý dạng bài như soạn tay (đổi 22/12): bản nháp `CODING` có MATCH, NUMERIC vẫn nhập được, không còn lỗi `ACTIVITY_TYPE_NOT_IN_SUBJECT`.
- Lỗi theo mẫu `{"code":"DRAFT_INVALID","details":{"errors":[{"path","code","message"}]}}`.
- Test: mỗi luật có một ca lỗi; bản nháp hợp lệ trả 0 lỗi; bản nháp `fromCourseJob` cũ vẫn hợp lệ.

### I3. Kéo media
- Job nền (cùng khuôn `ai_studio_jobs` hay bảng riêng, chốt ở I0) kéo từng file theo `sha256` từ ai-service (header `x-ai-service-key`, giống `HttpAiGateway`), kiểm `sha256` và `bytes`, gọi thẳng `MediaService` (vẫn qua `MediaSniffer`, `Sb3Inspector`, `JrInspector`).
- Lưu `source = 'AI'`, `source_ref = sha256`: nhập lại không tạo bản trùng. Ghi `render_spec` và `locale`.
- Gặp dòng media có sẵn (cùng `sha256`) mà `locale` hay `render_spec` khác bản nháp thì BÁO LỖI ở đúng `media[i]` (dòng nhập trước giữ spec; không lặng lẽ dùng spec cũ).
- Nằm NGOÀI transaction dựng cây (ghi file không rollback được). File mồ côi dọn bằng cơ chế sẵn có (`media_file_intents`).
- Hạn mức dung lượng 2 GB mỗi trung tâm vẫn áp; lỗi nói rõ `media[i]`.

### I4. Đường dựng mới
- Một transaction, đọc cây MỘT lần (không đọc lại sau mỗi lần thêm). Thứ tự như "Điều kiện từ hợp đồng". Thay `frame:` bằng UUID, chọn ảnh theo `locale` (bản `= teachingLanguage`, không có thì `locale = null`).
- Ghi `teacher_note`, `activities.meta`, `capstone` (`CapstoneFlagService`), `exam-config` (rules, sections, draw).
- Cuối: chạy lại kiểm luật xuất bản (dry-run) để `EXAM_CONFIG_MISMATCH` lộ ra lúc nhập, không đợi lúc giáo viên bấm xuất bản.
- Sửa `CourseBuilder.addExam` và `build` dùng chung đường này (đỡ hai đường lệch nhau).

### I5. Endpoint nhập và idempotency
- `POST` nhập (có `?dryRun=true`), quyền TEACHER (hay khoá dịch vụ, tuỳ I0), trung tâm từ host. Gọi lại cùng `draftId` trả đúng khoá đã tạo (khoá dòng `course_imports`).
- Hạn mức theo trung tâm; ghi `audit_log`. Không ghi nội dung bài vào log.
- Test: nhập bản nháp mẫu S3 (`import/B*.json`, `EX-*.json`, `TH-*.json`) và Jr (`import-jr/`); gọi lặp; trung tâm B không đụng được khoá của A; bản nháp sai ra đủ lỗi ở `dryRun`.

### I6. Nghiệm thu T1
- Chuyển hai khoá mẫu sang định dạng mới KHÔNG mất thông tin; chạy qua `dryRun` 0 lỗi; nhập vào môi trường thử; khoá mở ra đủ như bản trên prod (đếm chương, bài học, bài tập, đề thi, luật, media, capstone).
- Việc nghiệm thu chạy cùng AI; BE báo kết quả bằng số.

### I7. Sau T1 (không chặn)
- Studio hiện và sửa `teacher_note` ở màn soạn bài học (giáo viên thấy ghi chú, học sinh không thấy).
- Tính năng tự vẽ khối từ `render_spec` (hướng để dành ở T8).

## Việc kèm theo cần xong (không thuộc T1)

| Việc | Ai | Ghi chú |
|---|---|---|
| Mở 8 file dự án mẫu (T9) trong trình soạn thật, bấm cờ xanh | BE | Đã qua `JrInspector` và `Sb3Inspector` (21/12). Còn xem chạy thật và chấm theo rubric (cần AI gửi rubric). |
| Chạy lại khoá có bài ôn chương sau khi ai-service sửa `avoid` (UTF-16) | BE | `errorDetail` đã lên prod (21/12) nếu còn lỗi 400. |
| Dọn ổ đĩa VPS ai-service (85%, còn 2,8 GB) trước khi dựng container ảnh (T8) | BE | Xoá `backup-*.dump` cũ, `docker image prune`; xem số đo RAM thật của AI trước deploy. |
| Gỡ route `POST /api/moov-app/blocks/line` | AI | moov-app không gọi. |
| Bật `MOOV_APP_MARKDOWN_TABLES=true` | AI | Bản có bảng Markdown đã chạy trên prod từ 19/12. |

## Rủi ro và điểm mở

- **Cỡ một transaction:** ~300 bài tập, mỗi bài qua codec, kiểm media, đếm hạn mức. Đo thời gian trên bản nháp thật ở I4; nếu quá lâu thì tách theo chương (mỗi chương một transaction, nhập lại tiếp tục từ chỗ dừng). Việc này cần migration V143 đổi mô hình của `course_imports` (V142 có `course_id NOT NULL` và chỉ có dòng khi khoá đã dựng xong): `course_id` cho phép NULL, thêm cột trạng thái. Chỉ làm khi đo thấy cần.
- **Phụ thuộc ai-service:** endpoint tải file theo `sha256` chưa có; I3 không làm được trước khi AI làm xong và chốt thời gian giữ file.
- **Cỡ Activity:** đo bằng `String.length()` của JSON đã chuẩn hoá (UTF-16), không phải byte; Jackson có thể thêm trường `null`, AI chừa 5%.
- **Ảnh ngoài khối `IMAGE`** (`STEP.imageMediaId`, `Card.imageMediaId`, `leftImageMediaId`, `starterMediaId`) KHÔNG đổi theo ngôn ngữ (T12); ảnh có chữ phải nằm trong khối `IMAGE`.
- **`requiredSprites` phụ thuộc ngôn ngữ:** khoá vi và en dùng `minSprites`.
- **Quyền:** ai khởi động nhập (I0) quyết định có thêm khoá dịch vụ hay không; nếu thêm thì phải theo mẫu của `HttpAiGateway` (không lộ ra web).

## Tiến độ

| Lát | Trạng thái |
|---|---|
| I0 Chốt hợp đồng | Gửi AI 21/12. BE ĐỀ XUẤT và đã làm theo (chờ AI xác nhận): (1) ai bấm nhập: GIÁO VIÊN của trung tâm trong Studio, đăng nhập bằng cookie như mọi thao tác Studio, KHÔNG có khoá dịch vụ ghi được vào mọi trung tâm; BE tự kéo bản nháp VÀ media từ ai-service nên chỉ có một chiều gọi (moov-app tới ai-service, như mọi tính năng AI khác). (2) ai-service giữ bản nháp và media của một phiên bản ít nhất 7 ngày (giáo viên có thể bấm nhập vài ngày sau khi dựng xong, không phải 24 giờ). (3) ai-service thêm `GET /api/moov-app/courses/build/{jobId}/draft?version=<n>` trả JSON bản nháp T1 (cùng khuôn và cùng khoá `x-ai-service-key` với đường media). (4) Bản nháp ghi `targetCenterId` (trung tâm đích): bản kéo bằng `/from-ai` mà thiếu hay lệch thì 404 `DRAFT_NOT_FOUND` (không thì giáo viên đoán `draftId` là nhập được khoá của trung tâm khác); `draftId` chỉ `<jobId>[:v<n>]` với `jobId` gồm chữ, số, `_`, `-` (không dấu chấm, vì đi vào đường dẫn tới ai-service). |
| I1 Migration nền | Xong 21/12: `V142__course_import.sql`, `CourseImportSchemaIT` (5 ca). Chưa push. |
| I2 Schema và dryRun | Xong 21/12: `content.CourseImports` (kiểu bản nháp), `content.internal.ImportValidator` (gom mọi lỗi theo `path`, tái dùng codec, `ExamConfigService.validate`, `CoursePublishService.checkExamConfigs`, `CourseSubjects`), `ExamRulesDraft` thêm `minLessonsDone`, `requiresMock` (bộ dựng hết gán cứng `null, false`), `ImportValidatorIT` (9 ca). Chưa có endpoint (I5). Chưa push. |
| I3 Kéo media | Xong 21/12 theo hợp đồng đã chốt, kiểm bằng ai-service giả (`CourseImportMediaIT`, 10 ca); CHƯA thử với ai-service thật (endpoint của họ chưa có). `AiMediaSource` (+ `HttpAiMediaSource`: `GET /api/moov-app/courses/build/{jobId}/media/{sha256}`, `jobId` = phần trước `:v<n>` của `draftId`), `CourseImportMedia` (đối chiếu theo sha256 + locale, kéo song song 4 file, ngân sách `content.import_media_pull_seconds` = 240 giây, hết giờ hay lỗi tạm thì 503 `MEDIA_PULL_INCOMPLETE` và lần gọi lại kéo tiếp phần còn lại), `MediaService.storeAi` (cùng đường kiểm với tải lên tay, không qua hạn mức tải lên). Lỗi vĩnh viễn theo `media[i]`: `MEDIA_SHA_MISMATCH`, `MEDIA_BYTES_MISMATCH`, `MEDIA_UNSUPPORTED`, `STAGE_PROJECT_INVALID`, `JR_PROJECT_INVALID`, `MEDIA_GONE`, `MEDIA_CONFLICT` (cùng sha256 khác locale hay `render_spec`). Kéo NGOÀI transaction dựng cây (`CourseImportService.importCourse` dùng `TransactionTemplate` chỉ cho khâu dựng). Không có job nền riêng: kéo ngay trong lần gọi nhập (idempotent nên gọi lại là tiếp tục; các lần gọi lại cùng `draftId` chỉ tốn một lượt hạn mức). Biết trước: dựng khoá lỗi SAU khi kéo thì file đã kéo ở lại thư viện và tính dung lượng (nhập lại thì không kéo lại); cách tránh là `dryRun` tới 0 lỗi trước. |
| I4 Đường dựng mới | Xong 21/12: `CourseImportBuilder` là đường dựng DUY NHẤT (`CourseBuilder.build/addExam` giờ chỉ đổi kiểu rồi gọi nó); thêm `CourseTreeService.insertModule/insertLesson`, `ActivityService.insertAll` (không đọc lại cây), `CoursePublishService.checkExamAndCapstoneRules` (kiểm luật xuất bản ở cuối), `CourseImportBuilderIT` (6 ca). Chưa có `strings` (chữ trong ảnh): chưa có nơi lưu, chốt khi làm render lại ảnh (T8/T12), có thể cần V143. Chưa push. |
| I5 Endpoint và idempotency | Xong 21/12: `POST /api/admin/course-imports[?dryRun=true]` (TEACHER, trung tâm từ host; `CourseImportController`, `CourseImportService`). 201 tạo, 200 gọi lại cùng `draftId` (khoá tư vấn theo trung tâm+draftId, trả khoá cũ không kiểm lại); lỗi bản nháp 400 `DRAFT_INVALID` với `details.errors[{path,code,message}]` (tối đa 200, `truncated`); media chưa có ở thư viện 409 `MEDIA_NOT_READY` (kèm `details.media`), còn `dryRun` thì trả `mediaMissing`. Hạn mức theo trung tâm `content.imports_per_hour` (20) và `content.import_checks_per_hour` (120), V143, đếm NGOÀI transaction nên bản lỗi cũng tốn lượt. Caddy cho đường này 16MB. Audit `content.course_import` chỉ có draftId và số đếm. Quyền hiện là TEACHER đăng nhập bằng cookie: nếu I0 chốt ai-service tự gọi thì cần khoá dịch vụ (chưa làm). `CourseImportIT` 11 ca. Thêm `POST /api/admin/course-imports/from-ai {draftId}[?dryRun=true]`: BE tự kéo bản nháp từ ai-service (`AiMediaSource.fetchDraft`, đề xuất ở I0) rồi đi cùng đường; gọi lại cùng `draftId` không kéo gì và không tốn lượt. |
| I6 Nghiệm thu T1 | Chờ AI: BE xong phần của mình 21/12. Còn thiếu hai thứ từ phía AI: (1) bộ chuyển bài mẫu (`import/B*.json`, `EX-*.json`, `TH-*.json` là định dạng CŨ theo bài, không phải bản nháp T1) sang bản nháp T1; (2) lát I3 (kéo media), vì nhập thật cần media đã nằm trong thư viện. Công cụ đếm và so: `scripts/import-acceptance.py` (đếm bản nháp, in SQL đếm khoá đang chạy, so lệch, gọi `dryRun` in lỗi theo path). |
