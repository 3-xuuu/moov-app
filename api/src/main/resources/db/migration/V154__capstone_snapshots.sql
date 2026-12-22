-- Dự án tốt nghiệp, đợt 22/12: giữ riêng bản dự án em nộp. Trước đây giáo viên xem bản đang lưu, em sửa sau khi nộp là bài chấm đổi theo mà không ai biết.
-- Sân khấu Khối và Sân khấu Bé: bản chép của file trong bucket (storage_key). Xưởng App: thiết kế và khối. Nộp lại thì ghi đè. Bài nộp trước V154 không có dòng: giáo viên xem bản đang lưu.
CREATE TABLE capstone_snapshots (
    submission_id   uuid         NOT NULL,
    center_id       uuid         NOT NULL,
    activity_type   varchar(20)  NOT NULL,
    project_version integer      NOT NULL,
    storage_key     varchar(400),
    size_bytes      bigint,
    design          jsonb,
    blocks          jsonb,
    taken_at        timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_capstone_snapshots PRIMARY KEY (submission_id),
    CONSTRAINT fk_capstone_snapshots_submission FOREIGN KEY (submission_id) REFERENCES capstone_submissions(id) ON DELETE CASCADE,
    CONSTRAINT fk_capstone_snapshots_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_capstone_snapshots_content CHECK ((storage_key IS NULL) <> (design IS NULL))
);
CREATE INDEX ix_capstone_snapshots_key ON capstone_snapshots (storage_key) WHERE storage_key IS NOT NULL;

INSERT INTO platform_settings (key, value) VALUES
    ('capstone.unlock_percent', '80'),
    ('capstone.pass_total', '14');
