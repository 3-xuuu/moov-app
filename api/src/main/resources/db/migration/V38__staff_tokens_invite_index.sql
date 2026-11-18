-- V38: danh sách giáo viên đọc hạn của link mời MỚI NHẤT của từng người đang chờ (StaffMembersService.list): một câu con
-- theo (người, trung tâm) sắp theo created_at. Chỉ link mời mới cần index này nên là index riêng, không đụng token đặt mật khẩu.
CREATE INDEX ix_staff_tokens_invite_latest ON staff_tokens (staff_user_id, center_id, created_at DESC) WHERE purpose = 'INVITE';
