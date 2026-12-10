-- Dự án tốt nghiệp (Nhóm 11, K5c phần B): dấu vân tay của dự án lúc nộp (MD5 của facts với Sân khấu Khối và Sân khấu Bé, của thiết kế và khối với Xưởng App) để báo cho người chấm khi nhiều
-- em nộp dự án giống hệt nhau (chép bài, hay không sửa dự án mẫu). Chỉ để báo, không tự phạt: người chấm quyết định.
ALTER TABLE capstone_submissions ADD COLUMN fingerprint varchar(32);
CREATE INDEX ix_capstone_submissions_fingerprint ON capstone_submissions (center_id, course_id, fingerprint) WHERE fingerprint IS NOT NULL;
COMMENT ON COLUMN capstone_submissions.fingerprint IS 'MD5 nội dung dự án lúc nộp; hai bài của hai em khác nhau trùng dấu vân tay là nghi trùng.';
