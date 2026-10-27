-- V4: mời giáo viên (plan mục 4.5, 4.10).

-- ─── Token mời giáo viên ───────────────────────────────────────────────────────────────────
-- INVITE: link trong email mời, gắn với đúng một trung tâm (center_id). Hết hạn sau 7 ngày (các loại khác 24 giờ).
-- Token chỉ kích hoạt tư cách thành viên của trung tâm ghi trong dòng này, không thể dùng để vào trung tâm khác.
ALTER TABLE staff_tokens ADD COLUMN center_id uuid;
ALTER TABLE staff_tokens ADD CONSTRAINT fk_staff_tokens_center FOREIGN KEY (center_id) REFERENCES centers(id);

ALTER TABLE staff_tokens DROP CONSTRAINT ck_staff_tokens_purpose;
ALTER TABLE staff_tokens ADD CONSTRAINT ck_staff_tokens_purpose CHECK (purpose IN ('SET_PASSWORD', 'RESET_PASSWORD', 'INVITE'));
-- Chỉ token INVITE có trung tâm: token đặt mật khẩu thì không, và INVITE thiếu trung tâm là vô nghĩa.
ALTER TABLE staff_tokens ADD CONSTRAINT ck_staff_tokens_center CHECK ((purpose = 'INVITE') = (center_id IS NOT NULL));
