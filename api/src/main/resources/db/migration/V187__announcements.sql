-- Thông báo tự soạn (plan Nhóm 17 lát N3): trung tâm gửi học sinh, Moov gửi nhân sự trung tâm. Module inbox (announcements),
-- notification (hai ràng buộc kind và hai chỉ mục phục vụ thu hồi).

-- ─── Bản thông báo ─────────────────────────────────────────────────────────────────────────
-- Request chỉ ghi một dòng PENDING; job AnnouncementSender chép vào hộp thư của người nhận, mỗi transaction một mẻ theo con trỏ. Người
-- nhận tính lúc gửi, không chụp lúc soạn. Dòng không bị xoá: nó là lịch sử, là khoá idempotency của requestId và là số đếm hạn mức ngày
-- (thu hồi không trả lại lượt, nếu không gửi rồi thu hồi là cách gửi thông báo đẩy vô hạn tới trẻ em).
CREATE TABLE announcements (
    id               uuid         DEFAULT gen_random_uuid() NOT NULL,
    sender           varchar(8)   NOT NULL,
    center_id        uuid,
    audience         varchar(24)  NOT NULL,
    target_ids       jsonb        DEFAULT '[]' NOT NULL,
    owners_only      boolean      DEFAULT false NOT NULL,
    title            varchar(80)  NOT NULL,
    body             varchar(500) NOT NULL,
    title_en         varchar(80),
    body_en          varchar(500),
    status           varchar(16)  DEFAULT 'PENDING' NOT NULL,
    cursor_center_id uuid,
    cursor_id        uuid,
    recipients       integer      DEFAULT 0 NOT NULL,
    attempts         integer      DEFAULT 0 NOT NULL,
    next_attempt_at  timestamptz  DEFAULT now() NOT NULL,
    request_id       uuid         NOT NULL,
    created_by       uuid         NOT NULL,
    created_at       timestamptz  DEFAULT now() NOT NULL,
    sent_at          timestamptz,
    withdrawn_at     timestamptz,
    CONSTRAINT pk_announcements PRIMARY KEY (id),
    CONSTRAINT fk_announcements_center_id FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_announcements_created_by FOREIGN KEY (created_by) REFERENCES staff_users(id),
    -- requestId chỉ duy nhất trong MỘT người gửi (một trung tâm, hay Moov với center_id NULL): trung tâm khác đoán đúng cũng không đọc được.
    CONSTRAINT ux_announcements_request UNIQUE NULLS NOT DISTINCT (center_id, request_id),
    CONSTRAINT ck_announcements_sender CHECK (sender IN ('CENTER', 'MOOV')),
    CONSTRAINT ck_announcements_center CHECK ((sender = 'MOOV') = (center_id IS NULL)),
    CONSTRAINT ck_announcements_audience CHECK ((sender = 'CENTER' AND audience IN ('CENTER_STUDENTS', 'COURSE_STUDENTS'))
        OR (sender = 'MOOV' AND audience IN ('ALL_CENTERS', 'CENTERS'))),
    -- Gửi theo khoá mà mất id khoá thì không được thành gửi cả trung tâm.
    CONSTRAINT ck_announcements_targets CHECK (CASE
        WHEN jsonb_typeof(target_ids) <> 'array' THEN false
        WHEN audience = 'COURSE_STUDENTS' THEN jsonb_array_length(target_ids) = 1
        WHEN audience = 'CENTERS' THEN jsonb_array_length(target_ids) BETWEEN 1 AND 200
        ELSE jsonb_array_length(target_ids) = 0 END),
    CONSTRAINT ck_announcements_english CHECK ((sender = 'MOOV') = (title_en IS NOT NULL) AND (sender = 'MOOV') = (body_en IS NOT NULL)),
    CONSTRAINT ck_announcements_status CHECK (status IN ('PENDING', 'SENDING', 'SENT', 'WITHDRAWN', 'FAILED')),
    CONSTRAINT ck_announcements_recipients CHECK (recipients >= 0),
    CONSTRAINT ck_announcements_attempts CHECK (attempts >= 0)
);

-- Danh sách đã gửi và đếm hạn mức ngày của một người gửi.
CREATE INDEX ix_announcements_feed ON announcements (center_id, created_at DESC, id DESC);
-- Job gửi chỉ quét bản chưa xong.
CREATE INDEX ix_announcements_due ON announcements (next_attempt_at, created_at) WHERE status IN ('PENDING', 'SENDING');

COMMENT ON TABLE announcements IS 'Thông báo do người viết: trung tâm gửi học sinh (sender CENTER) hay Moov gửi nhân sự trung tâm (MOOV). Chữ là chữ người viết, hộp thư người nhận chép lại nên thu hồi xoá ở hộp thư.';
COMMENT ON COLUMN announcements.center_id IS 'Trung tâm gửi; NULL khi Moov gửi.';
COMMENT ON COLUMN announcements.target_ids IS 'COURSE_STUDENTS: [courseId]. CENTERS: các trung tâm nhận (tối đa 200). Còn lại rỗng.';
COMMENT ON COLUMN announcements.title IS 'Tiêu đề (của Moov: bản tiếng Việt).';
COMMENT ON COLUMN announcements.body IS 'Nội dung, xuống dòng là \n (của Moov: bản tiếng Việt).';
COMMENT ON COLUMN announcements.title_en IS 'Chỉ MOOV: bản tiếng Anh, cho mọi người không dùng giao diện tiếng Việt.';
COMMENT ON COLUMN announcements.status IS 'PENDING chưa gửi mẻ nào, SENDING đang gửi, SENT xong, WITHDRAWN đã thu hồi, FAILED bỏ sau nhiều lần lỗi hay trung tâm không còn hoạt động.';
COMMENT ON COLUMN announcements.cursor_center_id IS 'Con trỏ của bản Moov (đi cùng cursor_id): trung tâm của người cuối đã gửi.';
COMMENT ON COLUMN announcements.cursor_id IS 'Con trỏ: học sinh (CENTER) hay nhân sự (MOOV) cuối cùng đã gửi.';
COMMENT ON COLUMN announcements.recipients IS 'Số dòng hộp thư THẬT đã tạo, cộng dần theo mẻ.';
COMMENT ON COLUMN announcements.attempts IS 'Số lần lỗi liên tiếp; mẻ chạy được thì về 0.';
COMMENT ON COLUMN announcements.request_id IS 'Khoá idempotency của client.';
COMMENT ON COLUMN announcements.created_by IS 'Người soạn: để giáo viên chỉ thu hồi bản của mình. Không bao giờ tới người nhận.';

-- ─── Loại thông báo mới ────────────────────────────────────────────────────────────────────
-- ANNOUNCEMENT. Học sinh: params {announcementId, title, body}. Nhân sự: {announcementId, title, body, titleEn, bodyEn} (title, body là
-- bản tiếng Việt). Đây là ngoại lệ của luật "không lưu chữ hiển thị": chữ do người viết, không dịch theo kind được.
ALTER TABLE student_notifications DROP CONSTRAINT ck_student_notifications_kind;
ALTER TABLE student_notifications ADD CONSTRAINT ck_student_notifications_kind CHECK (kind IN ('CONTENT_NEW', 'RANK_UP', 'COURSE_EXPIRING', 'STREAK_REMINDER',
    'CAPSTONE_SUBMITTED', 'CAPSTONE_APPROVED', 'CAPSTONE_RETURNED', 'CERTIFICATE_ELIGIBLE', 'CERTIFICATE_ISSUED', 'CERTIFICATE_RETURNED', 'CERTIFICATE_REVOKED', 'WRITING_GRADED',
    'ANNOUNCEMENT'));

ALTER TABLE staff_notifications DROP CONSTRAINT ck_staff_notifications_kind;
ALTER TABLE staff_notifications ADD CONSTRAINT ck_staff_notifications_kind CHECK (kind IN ('ORDER_PAID', 'INQUIRY_NEW', 'CAPSTONE_WAITING', 'CERTIFICATE_WAITING',
    'WRITING_WAITING', 'AI_JOB_DONE', 'AI_JOB_FAILED', 'TOPUP_PAID', 'CREDIT_LOW', 'MIN_TOPUP_DUE', 'STORAGE_EXPIRING',
    'CENTER_REGISTERED', 'TOPUP_LARGE', 'PAYMENT_MISMATCH', 'AI_FAILURES', 'ANNOUNCEMENT'));

-- Thu hồi xoá theo dedupe_key ('announcement:<id>'); chỉ mục UNIQUE của hai hộp thư bắt đầu bằng người nhận nên không dùng được. Chỉ mục
-- từng phần: chỉ chứa dòng thông báo tự soạn, không làm nặng các loại khác.
CREATE INDEX ix_student_notifications_announcement ON student_notifications (dedupe_key) WHERE kind = 'ANNOUNCEMENT';
CREATE INDEX ix_staff_notifications_announcement ON staff_notifications (dedupe_key) WHERE kind = 'ANNOUNCEMENT';

-- ─── Setting ───────────────────────────────────────────────────────────────────────────────
-- Số thông báo tự soạn mỗi ngày của một trung tâm (ngày theo múi giờ trung tâm) và của Moov (giờ Việt Nam). 0 là tắt.
INSERT INTO platform_settings (key, value) VALUES ('announcement.center_per_day', '5');
INSERT INTO platform_settings (key, value) VALUES ('announcement.moov_per_day', '20');
