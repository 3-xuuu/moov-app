-- V11: hạn mức kích thước nội dung và điểm mặc định, sau lượt review tuần 4.
-- Trước đây chỉ có trần theo bài học (50 bài tập mỗi bài học), nên một giáo viên vẫn có thể dựng khoá hàng trăm MB: mọi lần
-- xuất bản đọc cả khoá vào RAM của một VM 1 vCPU, và snapshot đã xuất bản thì không bao giờ xoá.
INSERT INTO platform_settings (key, value) VALUES
    -- Tối đa bài tập của cả khoá, và cỡ JSON của một bài tập (ký tự). 500 x 32.000 ≈ 16MB là trần xấu nhất của một snapshot.
    ('content.max_activities_per_course', '500'),
    ('content.max_activity_bytes', '32000'),
    -- Điểm của một bài chấm điểm khi giáo viên không nhập (plan mục 4.9: XP tính từ điểm bài tập, tuần 6).
    ('content.default_activity_points', '10');

-- Một em học bình thường nộp mỗi 15 đến 20 giây (tối đa khoảng 240 lần/giờ): 1000 là quá rộng cho một tài khoản bị lạm dụng.
-- Chỉ hạ khi chưa ai đổi tay.
UPDATE platform_settings SET value = '600' WHERE key = 'learning.attempts_per_hour' AND value = '1000';
