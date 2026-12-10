-- V113 (Nhóm 11, K4c và K12): AI Buddy.
-- 1) Quyền AI Buddy kèm gói (K4c): sản phẩm cửa hàng mang cờ `ai_buddy_included`; cờ đi theo chuỗi sản phẩm -> đơn (chụp lúc tạo) -> lô mã -> quyền học
--    (enrollments), cùng cách `language` (V84) đi tới quyền học. Khoá có cờ thì gợi ý, tìm lỗi mã và Buddy KHÔNG trừ Kim cương (AiPipeline), nhưng vẫn qua công tắc AI,
--    phụ huynh cho dùng AI, IP, giờ nghỉ và trần ngày riêng `ai.buddy_included_daily_cap` (hay `ai_buddy_daily_cap` của sản phẩm).
-- 2) Tính năng AI mới `BUDDY` (K12): "Hỏi Buddy" trong trình soạn, tải .sb3 / .aia, ảnh chụp.
ALTER TABLE course_products ADD COLUMN ai_buddy_included boolean NOT NULL DEFAULT false;
ALTER TABLE course_products ADD COLUMN ai_buddy_daily_cap integer;
ALTER TABLE course_products ADD CONSTRAINT ck_course_products_buddy_cap CHECK (ai_buddy_daily_cap IS NULL OR ai_buddy_daily_cap BETWEEN 1 AND 500);
COMMENT ON COLUMN course_products.ai_buddy_included IS 'Gói kèm AI Buddy: quyền học tạo từ sản phẩm này dùng gợi ý, tìm lỗi mã và Buddy không trừ Kim cương (có trần ngày).';
COMMENT ON COLUMN course_products.ai_buddy_daily_cap IS 'Trần lượt AI Buddy mỗi em mỗi ngày của sản phẩm này; NULL là lấy setting ai.buddy_included_daily_cap.';

ALTER TABLE course_orders ADD COLUMN ai_buddy_included boolean NOT NULL DEFAULT false;
ALTER TABLE course_orders ADD COLUMN ai_buddy_daily_cap integer;
COMMENT ON COLUMN course_orders.ai_buddy_included IS 'Chụp cờ AI Buddy của sản phẩm lúc tạo đơn: sửa sản phẩm sau đó không đổi thứ người mua đã trả tiền.';
COMMENT ON COLUMN course_orders.ai_buddy_daily_cap IS 'Chụp trần ngày của sản phẩm lúc tạo đơn (NULL: theo setting).';

ALTER TABLE code_batches ADD COLUMN ai_buddy_included boolean NOT NULL DEFAULT false;
ALTER TABLE code_batches ADD COLUMN ai_buddy_daily_cap integer;
COMMENT ON COLUMN code_batches.ai_buddy_included IS 'Mã của lô này cấp quyền học kèm AI Buddy cho MỌI khoá của mã (Combo).';
COMMENT ON COLUMN code_batches.ai_buddy_daily_cap IS 'Trần ngày AI Buddy của lô (NULL: theo setting).';

ALTER TABLE enrollments ADD COLUMN ai_buddy_included boolean NOT NULL DEFAULT false;
ALTER TABLE enrollments ADD COLUMN ai_buddy_daily_cap integer;
COMMENT ON COLUMN enrollments.ai_buddy_included IS 'Khoá này kèm AI Buddy (từ mã của gói có cờ). Gia hạn bằng mã không cờ KHÔNG gỡ cờ; cờ chỉ có nghĩa khi quyền học còn hạn.';
COMMENT ON COLUMN enrollments.ai_buddy_daily_cap IS 'Trần ngày AI Buddy của quyền học (NULL: theo setting ai.buddy_included_daily_cap). Nhiều mã cùng khoá thì lấy trần lớn nhất.';

ALTER TABLE ai_requests DROP CONSTRAINT ck_ai_requests_feature;
ALTER TABLE ai_requests ADD CONSTRAINT ck_ai_requests_feature CHECK (feature IN ('HINT', 'PRONUNCIATION', 'CODE_DEBUG', 'BUDDY'));

INSERT INTO platform_settings (key, value) VALUES
    -- Công tắc riêng của Buddy, mặc định TẮT cho tới khi ai-service có `POST /api/moov-app/code/buddy` (cùng kiểu ai.code_debug_enabled).
    ('ai.buddy_enabled', 'false'),
    -- Giá mỗi lượt Buddy (Kim cương) khi khoá không kèm AI Buddy.
    ('ai.cost_buddy', '2'),
    -- Trần "dùng hợp lý" mỗi em mỗi ngày (ngày theo múi giờ trung tâm) cho khoá kèm AI Buddy: chốt 10/12 là 30 lượt. Tính riêng, không dính `ai.daily_cap`.
    ('ai.buddy_included_daily_cap', '30'),
    -- Độ dài tối đa câu hỏi của em (ký tự).
    ('ai.buddy_question_max_chars', '300'),
    -- Tải dự án làm ngoài app (.sb3, .aia): cỡ file tối đa (byte) và số lượt tải mỗi em mỗi giờ. File chỉ đi qua bộ nhớ, không lưu.
    ('ai.buddy_upload_max_bytes', '10485760'),
    ('ai.buddy_uploads_per_hour', '10'),
    -- Ảnh chụp màn hình (bước 3): mặc định TẮT; cỡ tối đa (byte) và số lượt Buddy mà MỘT ảnh tính vào trần ngày.
    ('ai.buddy_image_enabled', 'false'),
    ('ai.buddy_image_max_bytes', '2097152'),
    ('ai.buddy_image_uses', '3');
