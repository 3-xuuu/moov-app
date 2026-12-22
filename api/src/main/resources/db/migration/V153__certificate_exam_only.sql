-- Chứng chỉ của khoá KHÔNG có dự án tốt nghiệp (chủ dự án chốt 22/12): trước đây thiếu dự án là tự bỏ điều kiện dự án, nên khoá quên đánh dấu vẫn cấp chứng chỉ chỉ bằng điểm thi.
-- Giờ khoá có dự án thì đòi dự án được duyệt; khoá không có dự án chỉ cấp khi chủ khoá chọn rõ "chỉ cần thi đạt". Mặc định false: khoá cũ không có dự án tạm ngừng cấp tới khi chọn.
-- Chứng chỉ đã cấp giữ nguyên.
ALTER TABLE courses ADD COLUMN cert_exam_only boolean NOT NULL DEFAULT false;
COMMENT ON COLUMN courses.cert_exam_only IS 'Khoá không có dự án tốt nghiệp được cấp chứng chỉ chỉ bằng thi đạt. Đọc trực tiếp (không nằm trong bản xuất bản) nên đổi là có hiệu lực ngay.';
