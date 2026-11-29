-- V66 (B24): loại bài CODE_GRID (lập trình Robot trên lưới bằng khối lệnh) và kỷ lục của trung tâm.
-- Nội dung bài nằm trong activities.content (JSONB) như mọi loại bài; chỉ thêm giá trị vào ck_activities_type.
ALTER TABLE activities DROP CONSTRAINT ck_activities_type;
ALTER TABLE activities ADD CONSTRAINT ck_activities_type
    CHECK (type IN ('CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE', 'WRITING', 'SPEAKING', 'CODE_GRID'));

-- Kỷ lục: số khối ÍT NHẤT mà một em ở trung tâm đã dùng để GIẢI TRỌN bài CODE_GRID (về đích và nhặt đủ xu). Frame ghi "Kỷ lục lớp 5A" nhưng app không có
-- khái niệm lớp, nên tính theo trung tâm. Chỉ lưu con số, không lưu ai đạt (không lộ học sinh). Module learning.
-- Cập nhật bằng một câu UPSERT chỉ ghi khi số mới nhỏ hơn (`WHERE best_blocks > EXCLUDED.best_blocks`): hai lần nộp song song không ghi đè kỷ lục tốt hơn.
CREATE TABLE activity_records (
    center_id   uuid        NOT NULL,
    activity_id uuid        NOT NULL,
    best_blocks integer     NOT NULL,
    updated_at  timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_activity_records PRIMARY KEY (center_id, activity_id),
    CONSTRAINT fk_activity_records_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_activity_records_best CHECK (best_blocks >= 1)
);
COMMENT ON TABLE activity_records IS 'Kỷ lục theo trung tâm của bài CODE_GRID: số khối ít nhất đã dùng để giải trọn bài. Không lưu học sinh. Chỉ giảm (UPSERT có điều kiện).';
