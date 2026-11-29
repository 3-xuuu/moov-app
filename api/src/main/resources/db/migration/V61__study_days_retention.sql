-- G0f (plan GĐ3): study_days có một dòng cho mỗi (học sinh, trung tâm, ngày, bài học) và chưa có job dọn, nên bảng phình theo thời gian (V40 đã ghi chú).
-- StudyDaysPurger xoá dòng có ngày cũ hơn chừng này ngày. Mặc định và tối thiểu 730 (2 năm): dài hơn quyền học tối đa 12 tháng cộng một lần gia hạn.
-- Hệ quả cần biết: "độ đúng theo bài học" ở màn phụ huynh cộng MỌI dòng của khoá (StudentReports.lessonAccuracy, không giới hạn ngày), nên sau khi dòng cũ bị
-- xoá, độ đúng của bài học chỉ tính trong cửa sổ này. SettingValidator không cho đặt dưới 730: thấp hơn thì dòng của học sinh còn đang học bị xoá.
INSERT INTO platform_settings (key, value) VALUES ('learning.study_days_keep_days', '730');

-- Job dọn lọc theo `day`; khoá chính bắt đầu bằng student_id nên không dùng được. Không có chỉ mục này thì mỗi đêm quét tuần tự cả bảng.
CREATE INDEX ix_study_days_day ON study_days (day);
