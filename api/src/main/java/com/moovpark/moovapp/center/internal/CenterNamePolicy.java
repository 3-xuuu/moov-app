package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import org.springframework.http.HttpStatus;

/**
 * Luật tên trung tâm và tên người (rà soát bảo mật 16/11): các tên này hiện trong email gửi từ địa chỉ của Moov (mã kích hoạt gửi
 * phụ huynh, mời giáo viên). Luật chung ở {@link FreeTextPolicy}; ở đây chỉ là độ dài và mã lỗi. Chỉ áp cho nhập mới (đăng ký, lời
 * mời); email còn có dòng chú thích "tên do người dùng tự đặt, Moov không xác minh".
 */
final class CenterNamePolicy {

    static final int MIN_LENGTH = 2;
    static final int MAX_CENTER_NAME = 80;
    static final int MAX_PERSON_NAME = 120;

    private CenterNamePolicy() {
    }

    /**
     * @return tên đã cắt khoảng trắng đầu cuối
     * @throws ApiException 400 {@code CENTER_NAME_INVALID}
     */
    static String require(String raw) {
        String name = FreeTextPolicy.accept(raw, MIN_LENGTH, MAX_CENTER_NAME);
        if (name == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CENTER_NAME_INVALID",
                    "Tên trung tâm dài " + MIN_LENGTH + " đến " + MAX_CENTER_NAME + " ký tự, không chứa đường dẫn, email hay số điện thoại.");
        }
        return name;
    }

    /**
     * Tên người phụ trách và tên người được mời.
     *
     * @throws ApiException 400 {@code PERSON_NAME_INVALID}
     */
    static String requirePerson(String raw) {
        String name = FreeTextPolicy.accept(raw, MIN_LENGTH, MAX_PERSON_NAME);
        if (name == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PERSON_NAME_INVALID",
                    "Họ tên dài " + MIN_LENGTH + " đến " + MAX_PERSON_NAME + " ký tự, không chứa đường dẫn, email hay số điện thoại.");
        }
        return name;
    }
}
