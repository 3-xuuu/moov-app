-- Nhập khoá do AI sinh vào Studio (plan docs/MOOV_APP_NHAP_KHOA_AI_PLAN.md, lát I1): chỉ phần nền của schema. Chưa có code nào ghi vào các cột này; việc đó là của I3 (media), I4 (cây khoá), I5 (endpoint).

-- ─── Khoá idempotency của lần nhập ──────────────────────────────────────────────────────────────
-- Mỗi bản nháp của ai-service mang một draft_id (job id + số phiên bản, ví dụ "cb_7f3e:v1"). Gọi lại cùng draft_id ở cùng trung tâm trả đúng khoá đã tạo, không tạo khoá thứ hai
-- (cùng ý với "applied" của job AI ở Studio). Nhập lại để viết lại một khoá thì ai-service gửi draft_id khác (":v2") và ra một khoá nháp MỚI: không bao giờ ghi đè khoá cũ.
-- Dòng này chỉ có khi khoá đã dựng xong (cùng transaction với việc dựng cây), nên không có dòng "dở dang". Nếu sau này phải dựng theo từng chương (nhiều transaction) thì cần migration mới
-- (course_id cho phép NULL, thêm cột trạng thái): chỉ làm khi đo ở lát I4 thấy một transaction quá chậm. course_id ON DELETE CASCADE: giáo viên xoá hẳn khoá nháp (CourseService.delete)
-- thì dòng biến mất theo và cùng draft_id nhập lại được; không phải sửa code xoá khoá.
CREATE TABLE course_imports (
    id         uuid        DEFAULT gen_random_uuid() PRIMARY KEY,
    center_id  uuid        NOT NULL,
    draft_id   varchar(64) NOT NULL,
    course_id  uuid        NOT NULL,
    created_at timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT fk_course_imports_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_course_imports_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
    CONSTRAINT ux_course_imports_draft UNIQUE (center_id, draft_id),
    CONSTRAINT ux_course_imports_course UNIQUE (course_id),
    CONSTRAINT ck_course_imports_draft CHECK (draft_id ~ '^[A-Za-z0-9._:-]{1,64}$')
);

-- ─── Media do AI dựng ───────────────────────────────────────────────────────────────────────────
-- 'AI': file moov-app KÉO từ ai-service. source_ref = sha256 (hex, 64 ký tự) của file, nên ux_media_assets_source (V76) chống trùng khi nhập lại cùng file vào cùng trung tâm
-- (cùng cách "một chữ một giọng đọc" của TTS, V111). Khác TTS: ảnh AI HIỆN trong thư viện của giáo viên (LIST_FILTER chỉ ẩn TTS), vì giáo viên dùng lại được.
-- Hai file giống hệt byte nhưng khác locale/render_spec là MỘT dòng (dòng nhập trước giữ render_spec và locale); ai-service dựng ảnh theo ngôn ngữ ra byte khác nhau nên bình thường không đụng nhau.
-- Gặp dòng có sẵn mà locale hay render_spec khác bản nháp thì đường kéo media (lát I3) phải BÁO LỖI ở media[i], không lặng lẽ dùng spec cũ.
ALTER TABLE media_assets DROP CONSTRAINT ck_media_assets_source;
ALTER TABLE media_assets ADD CONSTRAINT ck_media_assets_source CHECK (source IN ('UPLOAD', 'MOOV', 'PIXABAY', 'TTS', 'RECORDED', 'AI'));
COMMENT ON COLUMN media_assets.source IS 'UPLOAD tự tải lên, MOOV chép từ kho ảnh chung, PIXABAY tải từ Pixabay, TTS audio đọc to dựng tự động (K8), RECORDED giọng thật của giáo viên thay TTS (chưa có giao diện), AI file kéo từ ai-service khi nhập khoá (source_ref = sha256 hex).';

-- render_spec: khối mô tả để dựng lại ảnh (DSL khối, kịch bản chụp sân khấu, trang giáo trình, kịch bản chụp giao diện) đúng như ai-service gửi, moov-app chỉ lưu. Để sau này moov-app tự vẽ lại
-- khối từ DSL. locale: ngôn ngữ của CHỮ TRONG ẢNH (vi hoặc en); NULL là ảnh không có chữ, dùng cho mọi ngôn ngữ. KHÔNG cột nào được trả cho học sinh hay vào bản xuất bản
-- (mọi câu SELECT của content liệt kê cột tường minh), và chỉ dòng source 'AI' mới có.
ALTER TABLE media_assets
    ADD COLUMN render_spec jsonb,
    ADD COLUMN locale      varchar(2),
    ADD CONSTRAINT ck_media_assets_render_spec CHECK (render_spec IS NULL OR (source = 'AI' AND jsonb_typeof(render_spec) = 'object' AND octet_length(render_spec::text) <= 65536)),
    ADD CONSTRAINT ck_media_assets_locale CHECK (locale IS NULL OR (source = 'AI' AND locale IN ('vi', 'en'))),
    ADD CONSTRAINT ck_media_assets_ai_ref CHECK (source <> 'AI' OR source_ref ~ '^[0-9a-f]{64}$');
COMMENT ON COLUMN media_assets.render_spec IS 'Chỉ source AI: mô tả để dựng lại ảnh ({type: blocks_dsl|stage_spec|source_file|ui_script, ...}). Không phát cho học sinh.';
COMMENT ON COLUMN media_assets.locale IS 'Chỉ source AI: ngôn ngữ của chữ trong ảnh (vi, en); NULL là ảnh không có chữ.';

-- ─── Ghi chú giáo viên và thông tin phụ của bài ─────────────────────────────────────────────────
-- Không có chỗ lưu thì nghiệm thu "không mất thông tin" của bản nháp khoá không đạt (file mẫu có teacherNote, mã bài, "dạy ở bài", câu dự phòng, cờ của câu thi).
-- Chỉ dành cho giáo viên: KHÔNG vào bản xuất bản, không đi qua API học sinh (mọi câu SELECT của content, learning, workshop liệt kê cột tường minh).
-- teacher_note là markdown, tối đa 8000 ký tự Unicode (Postgres đếm code point, lỏng hơn String.length() của Java đếm UTF-16: code Java phải kiểm 8000 đơn vị UTF-16 TRƯỚC, DB là hàng rào cuối);
-- không được rỗng hay chỉ có khoảng trắng và xuống dòng (dùng NULL). meta là JSON object tối đa 8 KB (byte của text jsonb).
ALTER TABLE lessons
    ADD COLUMN teacher_note text,
    ADD CONSTRAINT ck_lessons_teacher_note CHECK (teacher_note IS NULL OR (teacher_note !~ '^\s*$' AND char_length(teacher_note) <= 8000));
ALTER TABLE activities
    ADD COLUMN meta jsonb,
    ADD CONSTRAINT ck_activities_meta CHECK (meta IS NULL OR (jsonb_typeof(meta) = 'object' AND octet_length(meta::text) <= 8192));
COMMENT ON COLUMN lessons.teacher_note IS 'Ghi chú cho giáo viên (markdown, tối đa 8000 ký tự). Không phát cho học sinh, không vào bản xuất bản.';
COMMENT ON COLUMN activities.meta IS 'Thông tin phụ của bài tập cho giáo viên và công cụ nhập khoá (mã bài, dạy ở bài, câu dự phòng, cờ của câu thi). Không phát cho học sinh, không vào bản xuất bản.';
