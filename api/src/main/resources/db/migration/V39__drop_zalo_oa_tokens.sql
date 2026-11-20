-- Bỏ đăng nhập học sinh bằng SĐT và OTP qua Zalo ZNS (chủ dự án chốt 19/11, plan GĐ2 "Lát 0"): học sinh chỉ đăng nhập bằng
-- email, code gửi ZNS và giữ token Zalo OA đã xoá. Bảng này chỉ có dòng khi api chạy với sender zns; prod chạy
-- MOOVAPP_OTP_SENDER=off từ lần deploy đầu nên bảng trống. Token OA (nếu từng có) là bí mật đã hết dùng, không cần giữ.
-- Cột students.phone_* giữ nguyên: không xoá dữ liệu, chỉ không còn đường tạo tài khoản hay gửi OTP theo SĐT.
DROP TABLE IF EXISTS zalo_oa_tokens;
