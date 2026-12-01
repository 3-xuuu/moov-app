-- C5 (nhóm 6b): tên miền riêng của trung tâm (ví dụ hocvien.bee.vn thay cho bee.app.moovpark.com).
-- Mỗi trung tâm một tên miền (ux_center_domains_center), mỗi tên miền một trung tâm (ux_center_domains_host).
-- Chỉ dòng VERIFIED mới phân giải ra trung tâm và mới được Caddy xin chứng chỉ.
CREATE TABLE center_domains (
    id              uuid         DEFAULT gen_random_uuid() PRIMARY KEY,
    center_id       uuid         NOT NULL REFERENCES centers (id) ON DELETE CASCADE,
    -- Chữ thường, ASCII (tên miền tiếng Việt có dấu đã đổi sang punycode "xn--..."), tối đa 253 ký tự, ít nhất hai nhãn.
    host            varchar(253) NOT NULL,
    -- Chuỗi chủ trung tâm đặt vào bản ghi TXT _moov-verify.<host> để chứng minh họ điều khiển tên miền.
    verify_token    varchar(64)  NOT NULL,
    -- PENDING: mới thêm, chưa xác minh. VERIFIED: đã xác minh, bản ghi TXT còn và DNS còn trỏ về VM. LAPSED: từng xác minh nhưng hai lần kiểm lại liên tiếp không còn đúng: ngừng phục vụ và ngừng cấp chứng chỉ.
    status          varchar(10)  DEFAULT 'PENDING' NOT NULL,
    verified_at     timestamptz,
    last_checked_at timestamptz,
    -- Số lần kiểm lại liên tiếp thất bại: thoáng lỗi DNS (một lượt) không làm tên miền ngừng hoạt động; từ 2 lần liên tiếp thì LAPSED.
    check_failures  smallint     DEFAULT 0 NOT NULL,
    created_at      timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT ux_center_domains_host UNIQUE (host),
    CONSTRAINT ux_center_domains_center UNIQUE (center_id),
    CONSTRAINT ck_center_domains_host CHECK (host = lower(host) AND length(host) <= 253
        AND host ~ '^([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$'),
    CONSTRAINT ck_center_domains_status CHECK (status IN ('PENDING', 'VERIFIED', 'LAPSED')),
    CONSTRAINT ck_center_domains_verified CHECK ((status = 'PENDING') = (verified_at IS NULL))
);

CREATE INDEX ix_center_domains_verified ON center_domains (status) WHERE status = 'VERIFIED';

-- Số lần chủ trung tâm bấm "Kiểm tra" mỗi giờ (mỗi lần là vài truy vấn DNS ra ngoài) và số lần đổi hay gỡ tên miền mỗi ngày (chặn xoay vòng tên miền để làm Caddy xin chứng chỉ liên tục).
INSERT INTO platform_settings (key, value) VALUES ('domain.checks_per_hour', '20'), ('domain.changes_per_day', '10');
