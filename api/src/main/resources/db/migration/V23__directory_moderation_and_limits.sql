-- V23: Moov admin gỡ một trung tâm khỏi danh bạ công khai, và hai giới hạn của danh bạ chuyển sang platform_settings.
-- directory_blocked tách khỏi directory_listed: trung tâm vẫn giữ lựa chọn và nội dung của mình, Moov admin bỏ chặn là
-- thẻ hiện lại. Chặn không đụng tới app học sinh của trung tâm (muốn dừng cả trung tâm thì đổi status).
ALTER TABLE centers
    ADD COLUMN directory_blocked boolean DEFAULT false NOT NULL;

INSERT INTO platform_settings (key, value) VALUES
    -- Số lượt gọi GET /api/public/directory mỗi phút cho một IP.
    ('directory.searches_per_minute', '120'),
    -- Số môn học tối đa trên một thẻ trung tâm.
    ('directory.max_subjects', '6');
