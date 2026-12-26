-- Lượt AI miễn phí trước, Kim cương sau. Hai giới hạn: mỗi ngày ai.free_daily lượt (ngày theo ai.daily_cap_zone), và tổng theo mã đã kích hoạt có trả tiền
-- (ai.free_turns_per_code mỗi mã, giữ vốn AI dưới 10% tiền thu). Cả hai chung mọi trung tâm. Bài viết đếm riêng: ai.free_writing_per_code bài mỗi mã.
-- free_turns là số lượt miễn phí dòng đó dùng; lượt đã dùng = tổng của các dòng PENDING, DONE.
ALTER TABLE ai_requests ADD COLUMN free_turns integer NOT NULL DEFAULT 0;
ALTER TABLE ai_requests ADD CONSTRAINT ck_ai_requests_free_turns CHECK (free_turns >= 0 AND NOT (credits > 0 AND free_turns > 0));
-- Nút Nghe của tra từ giờ cũng ghi một dòng (không lưu chữ) để trừ vào tổng theo mã.
ALTER TABLE ai_requests DROP CONSTRAINT ck_ai_requests_feature;
ALTER TABLE ai_requests ADD CONSTRAINT ck_ai_requests_feature CHECK (feature IN ('HINT', 'PRONUNCIATION', 'CODE_DEBUG', 'BUDDY', 'LOOKUP', 'LOOKUP_SPEECH', 'WRITING_PRACTICE'));

CREATE INDEX ix_ai_requests_free_day ON ai_requests (student_id, created_at) WHERE free_turns > 0;

-- Tổng theo mã tính từ trước tới nay, mà nhật ký bị xoá sau ai.log_keep_days: AiMaintenance cộng số lượt của dòng sắp xoá vào đây. Chỉ có con số.
CREATE TABLE ai_free_turns_archive (
    student_id uuid        NOT NULL,
    feature    varchar(16) NOT NULL,
    turns      integer     NOT NULL,
    CONSTRAINT pk_ai_free_turns_archive PRIMARY KEY (student_id, feature),
    CONSTRAINT fk_ai_free_turns_archive_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT ck_ai_free_turns_archive_turns CHECK (turns > 0)
);

INSERT INTO platform_settings (key, value) VALUES
    -- Tắt thì trừ Kim cương ngay như trước. Tra từ và nút Nghe vẫn theo tổng theo mã.
    ('ai.free_turns_enabled', 'true'),
    ('ai.free_daily', '10'),
    ('ai.free_turns_per_code', '250'),
    ('ai.free_writing_per_code', '1'),
    -- Giá chấm bài viết theo hệ, thay ai.cost_writing.
    ('ai.cost_writing_toeic', '6'),
    ('ai.cost_writing_cambridge', '10'),
    ('ai.cost_writing_ielts', '16');
DELETE FROM platform_settings WHERE key = 'ai.cost_writing';
