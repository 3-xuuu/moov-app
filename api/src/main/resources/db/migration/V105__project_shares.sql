-- Link chạy thử sản phẩm cho phụ huynh (Nhóm 11, K7b): link riêng tư, CHỈ CHƠI, theo dõi dự án đang lưu của em (Xưởng App, Sân khấu Khối, Sân khấu Bé), hết hạn sau
-- workshop.share_days ngày. Token ngẫu nhiên 128 bit, DB chỉ giữ SHA-256 nên không dựng lại được: mỗi lần cần link mới là một dòng mới (Parent Pulse đặt vào email, mã hoá). Khác phòng
-- trưng bày (bản chụp cho bạn cùng trung tâm, giáo viên duyệt) và app đã cài (do em xuất bản): đây là link do HỆ THỐNG tạo cho phụ huynh, không qua duyệt, nên chỉ mở đúng host của trung tâm,
-- hết hạn nhanh và thu hồi được.
CREATE TABLE project_shares (
    id           uuid         DEFAULT gen_random_uuid() NOT NULL,
    token_hash   varchar(64)  NOT NULL,
    student_id   uuid         NOT NULL,
    center_id    uuid         NOT NULL,
    course_id    uuid         NOT NULL,
    activity_id  uuid         NOT NULL,
    kind         varchar(8)   NOT NULL,
    title        varchar(200) NOT NULL,
    created_at   timestamptz  DEFAULT now() NOT NULL,
    expires_at   timestamptz  NOT NULL,
    revoked_at   timestamptz,
    CONSTRAINT pk_project_shares PRIMARY KEY (id),
    CONSTRAINT ux_project_shares_token UNIQUE (token_hash),
    CONSTRAINT fk_project_shares_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT fk_project_shares_center FOREIGN KEY (center_id) REFERENCES centers(id) ON DELETE CASCADE,
    CONSTRAINT ck_project_shares_kind CHECK (kind IN ('APP', 'STAGE', 'JR')),
    CONSTRAINT ck_project_shares_expiry CHECK (expires_at > created_at)
);
CREATE INDEX ix_project_shares_student ON project_shares (student_id, center_id, created_at DESC);
COMMENT ON TABLE project_shares IS 'Link chơi thử dự án của em cho phụ huynh. title chụp tên bài lúc tạo. Phát dự án ĐANG lưu của em (không phải bản chụp); hết hạn hay thu hồi thì không mở được. Không chứa tên hay liên hệ của em.';

INSERT INTO platform_settings (key, value) VALUES
    ('workshop.share_days', '30'),
    ('workshop.share_reads_per_minute', '120'),
    ('workshop.shares_per_student', '20');
