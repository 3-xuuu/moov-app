-- V171 (Nhóm 15, P2): giáo viên chấm bài viết theo tiêu chí, thang điểm thô TOEIC Viết, chuông báo em bài đã chấm.

-- TOEIC_RAW: tổng điểm thô của các câu viết (đủ 8 câu là 28), KHÔNG quy ra 0 đến 200 vì ETS không công bố bảng quy đổi. TOEIC_SCALED giữ nguyên cho Nghe, Đọc.
ALTER TABLE lessons DROP CONSTRAINT ck_lessons_score_scale;
ALTER TABLE lessons ADD CONSTRAINT ck_lessons_score_scale CHECK (score_scale IN ('NONE', 'IELTS_BAND', 'TOEIC_SCALED', 'TOEIC_RAW'));

-- Điểm từng tiêu chí ({"CONTENT": 4, ...}); score vẫn là điểm của bài, server tính từ đây. NULL: chấm bằng một điểm số (điểm cũ, hay bài không có bộ tiêu chí).
ALTER TABLE exam_writing_grades ADD COLUMN criteria jsonb;
ALTER TABLE exam_writing_grades ADD CONSTRAINT ck_exam_writing_grades_criteria CHECK (criteria IS NULL OR jsonb_typeof(criteria) = 'object');

ALTER TABLE student_notifications DROP CONSTRAINT ck_student_notifications_kind;
ALTER TABLE student_notifications ADD CONSTRAINT ck_student_notifications_kind CHECK (kind IN ('CONTENT_NEW', 'RANK_UP', 'COURSE_EXPIRING', 'STREAK_REMINDER',
    'CAPSTONE_SUBMITTED', 'CAPSTONE_APPROVED', 'CAPSTONE_RETURNED', 'CERTIFICATE_ELIGIBLE', 'CERTIFICATE_ISSUED', 'CERTIFICATE_RETURNED', 'CERTIFICATE_REVOKED', 'WRITING_GRADED'));
