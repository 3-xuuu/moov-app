package com.moovpark.moovapp.student;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Tài khoản đăng nhập bằng tên (Nhóm 19) cho module ngoài: tạo tài khoản cùng transaction với việc kích hoạt mã thẻ (module {@code code}), rồi mở phiên. Kèm hình dạng {@code Session}
 * mà mọi đường đăng nhập của học sinh trả về.
 */
public interface StudentSignIn {

    /** @param deviceRegistered false nếu tài khoản đã đủ máy: app hiện danh sách để xoá một máy rồi {@code POST /devices/current} */
    record Session(StudentView student, boolean deviceRegistered, List<ProfileView> profiles) {

        public Session(StudentView student, boolean deviceRegistered) {
            this(student, deviceRegistered, null);
        }
    }

    /**
     * @param contact email hay SĐT dạng che; tài khoản không có cả hai là tên đăng nhập
     * @param username null nếu chưa bật đăng nhập bằng tên
     * @param hasParentEmail có email bố mẹ (của chính hồ sơ hay của gia đình)
     */
    record StudentView(UUID id, String contact, String locale, String username, boolean mustChangePassword, boolean hasParentEmail) {
    }

    /** Hồ sơ con để chọn sau OTP (gia đình nhiều con): {@code student} rỗng và chưa có phiên học. */
    record ProfileView(UUID id, String name, String avatar) {
    }

    /** Kiểm luật tên đăng nhập và mật khẩu, không đụng DB: gọi TRƯỚC khi đụng mã thẻ. 400 {@code USERNAME_INVALID}, {@code PASSWORD_WEAK}. */
    void requireValidCredentials(String username, String password);

    /**
     * Chạy việc đặt tên đăng nhập dưới trần số lần trùng tên theo IP: người cầm một mã thẻ không dò được hàng loạt tên nào đã có tài khoản. Chỉ hỏi trước, trùng tên thật mới đếm: cả lớp chung một
     * router cùng tạo tài khoản không khoá nhau.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 429 {@code RATE_LIMITED}
     */
    <T> T limitTakenUsernames(String clientIp, Supplier<T> action);

    /**
     * Tạo tài khoản mới đăng nhập bằng tên, chạy trong transaction của người gọi: việc sau đó lỗi thì không còn dòng nào.
     *
     * @param centerId trung tâm nơi bé tự tạo (giáo viên ở đó được đặt lại mật khẩu)
     * @throws com.moovpark.moovapp.shared.error.ApiException 409 {@code USERNAME_TAKEN}
     */
    UUID createAccount(String username, String password, String locale, UUID centerId);

    /** Mở phiên học và đặt cookie, đăng ký máy. Gọi SAU khi commit. Không mở phiên gia đình và thu hồi phiên gia đình còn sót của trình duyệt. */
    Session signIn(UUID studentId, HttpServletRequest request, HttpServletResponse response);
}
