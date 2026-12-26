-- Bài nghe (LISTENING): lời băng, một file âm thanh và câu hỏi như bài đọc.
ALTER TABLE activities DROP CONSTRAINT ck_activities_type;
ALTER TABLE activities ADD CONSTRAINT ck_activities_type
    CHECK (type IN ('CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE', 'WRITING', 'SPEAKING', 'CODE_GRID', 'PASSAGE', 'LISTENING', 'CODE_TEXT', 'APP_BUILDER', 'BLOCK_STAGE', 'BLOCK_JR', 'TALK'));

-- Đơn tạo âm thanh bài nghe: MỘT lần gọi máy đọc trong MỘT request của giáo viên. Tiền như Giọng đọc AI (V147): ký tự dư trước, thiếu thì code của trung tâm. Bảng riêng vì read_aloud_orders
-- gắn với khoá, bản xuất bản và job. Đơn hỏng thì hoàn ngay và bỏ request_id để gửi lại cùng mã được; đơn PENDING quá lâu (api chết giữa chừng) được hoàn ở lần sau hoặc bởi job dọn.
-- media_id SET NULL: trung tâm xoá file ở thư viện thì đơn còn để đối soát, lần sau tạo lại là tính tiền.
CREATE TABLE listening_audio_orders (
    id               uuid        DEFAULT gen_random_uuid() NOT NULL,
    center_id        uuid        NOT NULL,
    request_id       uuid,
    created_by       uuid        NOT NULL,
    language         varchar(8)  NOT NULL,
    script_hash      varchar(64) NOT NULL,
    chars            integer     NOT NULL,
    chars_per_credit integer     NOT NULL,
    credits          integer     NOT NULL,
    leftover_used    integer     NOT NULL,
    status           varchar(16) DEFAULT 'PENDING' NOT NULL,
    media_id         uuid,
    created_at       timestamptz DEFAULT now() NOT NULL,
    settled_at       timestamptz,
    CONSTRAINT pk_listening_audio_orders PRIMARY KEY (id),
    CONSTRAINT fk_listening_audio_orders_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_listening_audio_orders_created_by FOREIGN KEY (created_by) REFERENCES staff_users(id),
    CONSTRAINT fk_listening_audio_orders_media FOREIGN KEY (media_id) REFERENCES media_assets(id) ON DELETE SET NULL,
    CONSTRAINT ux_listening_audio_orders_request UNIQUE (center_id, request_id),
    CONSTRAINT ck_listening_audio_orders_status CHECK (status IN ('PENDING', 'DONE', 'REFUNDED')),
    CONSTRAINT ck_listening_audio_orders_settled CHECK ((status = 'PENDING') = (settled_at IS NULL)),
    CONSTRAINT ck_listening_audio_orders_amounts CHECK (chars > 0 AND chars_per_credit > 0 AND credits >= 0 AND leftover_used >= 0 AND leftover_used <= chars)
);
-- Cùng một lời băng chỉ được đọc một lần tại một thời điểm.
CREATE UNIQUE INDEX ux_listening_audio_orders_pending ON listening_audio_orders (center_id, language, script_hash) WHERE status = 'PENDING';
CREATE INDEX ix_listening_audio_orders_done ON listening_audio_orders (center_id, language, script_hash, created_at DESC) WHERE status = 'DONE';
CREATE INDEX ix_listening_audio_orders_media ON listening_audio_orders (media_id);
COMMENT ON TABLE listening_audio_orders IS 'Đơn tạo âm thanh bài nghe của trung tâm. Đối soát với credit_ledger qua ref_type = listening_audio_order. Cùng lời băng đã tạo và file còn thì dùng lại, không tính tiền.';

-- Lượt nghe của đề thi do máy chủ đếm, để tải lại trang không nghe thêm được: {activityId: {done: [mã lượt], open: mã lượt đang mở, since: giờ mở}}.
ALTER TABLE exam_attempts ADD COLUMN listening_plays jsonb DEFAULT '{}'::jsonb NOT NULL;
COMMENT ON COLUMN exam_attempts.listening_plays IS 'Lượt nghe bài nghe đã dùng trong lần thi (ExamPlays).';

INSERT INTO platform_settings (key, value) VALUES
    ('listening.audio_requests_per_hour', '30');
