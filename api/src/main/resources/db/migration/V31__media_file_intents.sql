-- File media có thể đang nằm ở bucket riêng tư mà không có dòng media_assets (module content, plan mục 4.8).
-- File luôn ghi và xoá NGOÀI transaction DB (lời gọi GCS), nên máy sập giữa lúc ghi file và lúc ghi dòng, commit lỗi không rõ
-- kết quả, hay xoá file sau commit bị lỗi đều để lại file không ai dùng: tốn tiền lưu, và là dữ liệu của trẻ em không còn
-- đường xoá.
--
-- Ghi dòng ở đây TRƯỚC khi tải file lên, và trong cùng transaction xoá dòng media_assets. Bỏ dòng khi file đã có chủ
-- (đăng ký xong, cùng transaction thêm media_assets) hoặc đã xoá xong. Dòng còn treo quá next_check_at thì job
-- MediaFileJanitor xử lý: key có dòng media_assets thì chỉ bỏ dấu, không thì xoá file. Job KHÔNG BAO GIỜ duyệt cả bucket để
-- so với DB: một DB không khớp bucket (VM thử tải dùng chung khoá, DB khôi phục từ backup cũ) không làm xoá hàng loạt.
CREATE TABLE media_file_intents (
    storage_key   varchar(200) NOT NULL,
    -- Lần tải lên: một ngày (để không bao giờ chạm file của một lần tải lên chậm còn đang chạy). Lần xoá: một giờ.
    -- Job nhận việc bằng cách lùi mốc này (FOR UPDATE SKIP LOCKED), nên hai instance không làm trùng.
    next_check_at timestamptz  NOT NULL,
    CONSTRAINT pk_media_file_intents PRIMARY KEY (storage_key)
);

CREATE INDEX ix_media_file_intents_due ON media_file_intents (next_check_at);

COMMENT ON TABLE media_file_intents IS 'File media có thể nằm ở bucket mà chưa (hoặc không còn) dòng media_assets. MediaFileJanitor dọn dòng quá hạn.';
