-- Dọn weekly_xp (nợ kỹ thuật của B5). Mỗi (trung tâm, tuần, học sinh, khoá) một dòng nên bảng lớn dần theo số tuần; bảng xếp hạng
-- chỉ đọc tuần hiện tại. Giữ ngần ấy tuần gần nhất cho lịch sử.
INSERT INTO platform_settings (key, value) VALUES ('leaderboard.keep_weeks', '26');

-- Mọi chỉ mục của weekly_xp bắt đầu bằng center_id; job dọn lọc theo tuần nên cần chỉ mục riêng, nếu không mỗi lô xoá quét cả bảng.
CREATE INDEX ix_weekly_xp_week ON weekly_xp (week_start);
