# AI tạo cả khóa — cấu trúc hiện có & hướng mở rộng

> **Cập nhật 26/11:** mục 4 dưới đây đã làm (V58, `StudioCourseService`, `CourseJobRunner`, `CourseBuilder`). Khác đề xuất: dùng HAI job (`OUTLINE` rồi `COURSE`, không một job cha hai phase), endpoint là `/api/admin/ai/course/outline`, `/course/{id}/generate`, `/course-jobs/{id}`, `/course-jobs/{id}/apply` và `/api/admin/ai/translate`; `apply` dựng khoá qua `StudioDrafts.createCourse`. Mô tả hiện hành ở `AGENTS.md`, mục "AI tạo cả khoá và dịch khoá". Phần còn lại của file giữ làm lịch sử.

Mục đích: giao cho dev/AI làm chức năng "AI tạo cả khóa" (module → lesson → activity). Hiện tại AI chỉ sinh **activity (bài tập) trong 1 lesson có sẵn**.

## 1. Cấu trúc dữ liệu khóa học

```
Course (courses)          title, description, world, teaching_language (en|vi), levels[]
 └─ Module (course_modules)   title, position
     └─ Lesson (lessons)      title, kind (STANDARD|EXAM), time_limit_minutes (EXAM), position
         └─ Activity          type, title, points, section (EXAM), content (jsonb), hint_enabled, position
```

- Activity type AI sinh được hiện nay: `MCQ, FILL_BLANK, MATCH, ORDER, FLASHCARD`
  (`StudioJobService.TYPES`). Chưa có: CONTENT, NUMERIC, DIALOGUE, WRITING, SPEAKING.
- `section` chỉ dùng khi lesson là `EXAM`.
- Giới hạn (PlatformSettings): `content.max_modules_per_course`, `content.max_lessons_per_module`,
  `content.max_activities_per_lesson`, `content.max_activities_per_course`. Batch lưu tối đa 50 activity/lần.

## 2. Flow hiện tại (1 lesson)

```
FE AiGenerateScreen (web/src/features/center-admin/ui/studio/ai/)
  route: /t/[slug]/admin/courses/[courseId]/lessons/[lessonId]/ai
   │ POST /api/admin/ai/generate   (JSON, hoặc multipart: request + file ≤ 20MB)
   ▼
StudioController  (api/.../ai/internal)            -> 202 + Job
   ▼
StudioJobService.request()
   - check ai.enabled + gateway.canGenerate()
   - StudioDrafts.lesson(center, course, lesson)   (content module public API)
   - validate types, section, có ít nhất 1 nguồn (topic/instructions/sourceText/sourceUrl/file)
   - 1 job active / center (unique index ux_ai_studio_jobs_active)
   - rate limit ai.studio_jobs_per_day / center
   - file: ai-service `sources/extract` (qua AiGateway.extractText); URL: StudioSources -> source_text (cắt ai.studio_source_max_chars)
   - detect contentLanguage (auto theo nguồn, không có thì theo teaching_language của khóa)
   - INSERT ai_studio_jobs (status PENDING, params jsonb, source_text)
   ▼
StudioJobProcessor.runOnce()  (worker, FOR UPDATE SKIP LOCKED, retry 3 lần: 2/4 phút)
   - MỖI activity = 1 lần gọi gateway.generateActivity()  (ngoài transaction DB)
   - ghi tiến độ vào result.items[] sau từng bài  -> retry chỉ gọi bài chưa DONE (không tốn tiền 2 lần)
   - StudioDrafts.normalize() qua ActivityCodec; sai format -> INVALID_OUTPUT
   - >=1 bài OK => job DONE (kèm failed[]); tất cả hỏng => retry/FAILED
   - xong job: xoá source_text (NULL)
   ▼
AiGateway (off | fake | http)  ->  HttpAiGateway
   POST {ai-service}/api/moov-app/activities/generate   (moovpark-ai-service)
   ▼
FE poll GET /api/admin/ai/jobs/{id} -> hiển thị drafts -> giáo viên chọn
   ▼
POST /api/admin/courses/{c}/lessons/{l}/activities/batch   (CourseTreeController, 1 transaction)
```

Bảng `ai_studio_jobs` (V53): `center_id, requested_by, course_id, lesson_id, kind ('GENERATE'), params, source_text, status, attempts, next_attempt_at, locked_until, result {items:[{type,status,errorCode,activity}]}, error_code, last_error, created_at, finished_at`.
Draft nằm trong `result.items[].activity` tới khi giáo viên lưu hoặc bị dọn sau `ai.studio_job_keep_days`.

## 3. API sẵn có để dựng khóa (không cần viết mới)

Base `/api/admin/courses`:

| Việc | Endpoint |
|---|---|
| Tạo khóa | `POST /api/admin/courses` `{title}` |
| Thêm module | `POST /{courseId}/modules` |
| Thêm lesson | `POST /{courseId}/modules/{moduleId}/lessons` (title, kind, timeLimitMinutes) |
| Thêm 1 activity | `POST /{courseId}/lessons/{lessonId}/activities` |
| Thêm nhiều activity | `POST /{courseId}/lessons/{lessonId}/activities/batch` (≤ 50) |
| Sắp xếp | `PUT .../modules/order`, `.../lessons/order`, `.../activities/order` |
| Publish | `POST /{courseId}/publish` |

Service tương ứng: `CourseTreeService` (addModule/addLesson/...), `ActivityService.createBatch`, `CourseService` (tạo khóa), `CoursePublishService`.
Module `ai` **không** được đọc bảng `courses/lessons` trực tiếp → mọi truy cập qua `content.StudioDrafts` (public API của module content). Làm tính năng mới cũng phải theo quy tắc này.

## 4. Chức năng "AI tạo cả khóa" — đề xuất

### 4.1 Hai tầng gọi AI
1. **Outline** (1 call): từ chủ đề/nguồn/level/tuổi → cây `modules[] → lessons[] → plan activity (type + chủ đề con)`. Chưa tạo activity.
2. **Activity** (N call): với từng lesson, dùng pipeline hiện có (`generateActivity`) cho từng activity trong plan.

Teacher duyệt/sửa outline trước khi sinh nội dung (tránh tốn tiền AI sai hướng).

### 4.2 Job mới
- Thêm `kind = 'COURSE'` vào `ck_ai_studio_jobs_kind` (migration mới, VD V5x). Giữ `'GENERATE'` cho lesson.
- Phương án A (khuyên dùng): **job cha `COURSE`** + `result` chứa outline + tiến độ từng lesson/activity:
  ```json
  { "outline": { "modules": [ { "title": "...", "lessons": [ { "title": "...", "kind": "STANDARD",
        "plan": [ {"type":"MCQ","topic":"..."} ] } ] } ] },
    "items": [ { "path": "m0.l1.a2", "type":"MCQ", "status":"DONE|PENDING|FAILED", "errorCode":null, "activity":{...} } ] }
  ```
  Lý do: tái dùng worker, retry không trả tiền 2 lần, claim/lock, cleanup.
- `course_id`/`lesson_id` hiện NOT NULL → với job COURSE: `lesson_id` cho phép NULL (hoặc tạo khóa/draft rỗng trước rồi gắn course_id). Cần sửa `StudioDrafts.lesson()` check và constraint FK.
- Ràng buộc "1 job active / center" giữ nguyên (job cả khóa dài hơn → cân nhắc timeout/`locked_until` gia hạn theo từng activity, đã có).

### 4.3 Endpoint mới (đề xuất)
```
POST /api/admin/ai/course/outline        -> 202 Job (kind COURSE, phase OUTLINE)
GET  /api/admin/ai/jobs/{id}             -> (dùng chung) trả outline khi xong
POST /api/admin/ai/course/{jobId}/generate  -> body: outline đã sửa -> chuyển phase CONTENT
POST /api/admin/ai/course/{jobId}/apply  -> tạo Course/Module/Lesson/Activity thật trong 1 transaction
```
`apply` phải nằm ở module `content` (thêm hàm public kiểu `StudioDrafts.createCourseFromDraft(...)`), dùng `CourseTreeService` + `ActivityService.createBatch`, kiểm tra các giới hạn ở mục 1, ghi `AuditLog`.

### 4.4 ai-service (`moovpark-ai-service`)
- Thêm endpoint `POST /api/moov-app/courses/outline` (input: subject, level, learnerAge, instructionLanguage, contentLanguage, sourceText, số module/lesson mong muốn; output: outline JSON có schema chặt).
- Mở rộng `AiGateway` thêm `generateOutline(requestId, CourseOutlineInput)`; cập nhật `OffAiGateway`, `FakeAiGateway` (cho test), `HttpAiGateway`.
- Không gửi dữ liệu định danh (tên/email/id trung tâm) — giữ nguyên nguyên tắc hiện có.

### 4.5 Frontend
- Màn mới ở `/t/[slug]/admin/courses/new/ai` (hoặc nút "AI tạo cả khóa" ở `CoursesScreen`): form nguồn (tái dùng `AiGenerateScreen`) → xem/sửa outline (cây kéo thả, đổi tên, bỏ/ thêm lesson, đổi type) → progress từng lesson → preview → Apply.
- Tái dùng component draft preview của `AiGenerateScreen`.

### 4.6 Điểm cần quyết định / lưu ý
- Chi phí: Moov trả. Job cả khóa = rất nhiều call → cần quota riêng (VD `ai.studio_course_jobs_per_day`, giới hạn số lesson/activity tối đa một job) thay vì dùng chung `ai.studio_jobs_per_day`.
- Chỉ 5 type được AI sinh → outline chỉ được chọn trong `StudioJobService.TYPES`.
- EXAM lesson: cần `timeLimitMinutes` + `section`.
- Partial failure: cho phép apply phần thành công, báo bài hỏng (giống `failed[]` hiện tại).
- Product decisions: catalog Moov là read-only → AI chỉ tạo khóa của trung tâm (`center_id`), không đụng khóa kho Moov.
- Test: theo mẫu `ai/internal/StudioIT.java`, `AiIT.java`, `content/internal/ExamStudioIT.java`; e2e `web/e2e/studio.spec.ts`.

## 5. File cần đọc trước khi làm
| File | Vì sao |
|---|---|
| `api/.../ai/internal/StudioJobService.java` | request, validate, rate limit, tạo job |
| `api/.../ai/internal/StudioJobProcessor.java` | worker, retry, ghi tiến độ |
| `api/.../ai/internal/AiGateway.java` (+ Http/Fake/Off) | hợp đồng gọi ai-service |
| `api/.../ai/internal/StudioSources.java` | đọc URL (file do ai-service đọc) |
| `api/.../content/StudioDrafts.java` | cổng module content cho AI |
| `api/.../content/internal/CourseTreeService.java` | tạo module/lesson |
| `api/.../content/internal/ActivityService.java` | `createBatch`, giới hạn |
| `api/src/main/resources/db/migration/V53__ai_studio_jobs.sql` | schema job |
| `web/src/features/center-admin/ui/studio/ai/AiGenerateScreen.tsx` | UI hiện tại |
| `docs/MOOV_APP_GIAI_DOAN_2_PLAN.md` | plan B19 / hợp đồng ai-service mục 6 |
