-- V12: kho giáo trình Moov và "Thêm vào app" (plan mục 4.8, tuần 5, lát B1).
--
-- Trung tâm MOOV soạn khoá bằng chính Studio của trung tâm. Chủ trung tâm MOOV bật is_library cho khoá đã xuất bản thì
-- khoá hiện trong kho. Trung tâm khác bấm "Thêm vào app" thì có một dòng center_courses: từ đó phát mã cho khoá kho
-- (giá theo nguồn LIBRARY, setting code.credit_cost) và học sinh học bản xuất bản mới nhất của trung tâm MOOV.
--
-- Chỉ khoá của trung tâm MOOV được bật is_library. Ràng buộc này không viết được bằng CHECK (cần đọc bảng centers),
-- nên service kiểm tra (LibraryService).
ALTER TABLE courses ADD COLUMN is_library boolean DEFAULT false NOT NULL;

-- Không có index riêng cho is_library: kho nhỏ (vài chục khoá), danh sách sắp theo bản xuất bản mới nhất nên index theo title không dùng được.

-- ─── Khoá kho trung tâm đã thêm vào app (module content) ──────────────────────────────────────
-- Gỡ khỏi app là xoá mềm (removed_at): học sinh đã kích hoạt mã vẫn học tới hết hạn, chỉ không phát mã mới được.
-- Xoá cứng thì enrollments còn trỏ vào khoá mà không còn đường đọc bản xuất bản. Thêm lại thì xoá removed_at.
-- Moov tắt is_library sau khi trung tâm đã thêm: dòng ở đây giữ nguyên, trung tâm vẫn phát mã được; chỉ trung tâm
-- chưa thêm là không thấy khoá trong kho nữa. Gỡ hẳn nội dung vì khiếu nại là việc của Moov admin (tuần 7).
CREATE TABLE center_courses (
    center_id  uuid        NOT NULL,
    course_id  uuid        NOT NULL,
    added_by   uuid        NOT NULL,
    added_at   timestamptz DEFAULT now() NOT NULL,
    removed_at timestamptz,
    CONSTRAINT pk_center_courses PRIMARY KEY (center_id, course_id),
    CONSTRAINT fk_center_courses_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT fk_center_courses_course FOREIGN KEY (course_id) REFERENCES courses(id),
    CONSTRAINT fk_center_courses_added_by FOREIGN KEY (added_by) REFERENCES staff_users(id)
);

-- Đếm số trung tâm đã thêm một khoá kho (Moov admin, gỡ nội dung).
CREATE INDEX ix_center_courses_course ON center_courses (course_id);
