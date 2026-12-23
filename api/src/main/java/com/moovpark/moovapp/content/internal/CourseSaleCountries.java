package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.shared.IsoCountries;
import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;

import java.util.List;

/**
 * Nơi hiện và bán một khoá (V160), như chọn quốc gia phát hành ở cửa hàng ứng dụng.
 *
 * @param all       true: mọi nước, {@code countries} bị bỏ qua
 * @param countries mã ISO 3166-1 alpha-2 (hoa hay thường đều được); ít nhất một khi {@code all} là false
 */
record CourseSaleCountries(@NotNull Boolean all, @Size(max = 300) List<String> countries) {

    /** Giá trị cột {@code courses.sale_countries}: null là mọi nước, không thì mã viết hoa, bỏ trùng, xếp theo chữ cái. */
    String[] column() {
        if (all) {
            return null;
        }
        String[] codes = countries == null ? new String[0]
                : countries.stream().map(code -> code == null ? "" : code.trim().toUpperCase(java.util.Locale.ROOT)).distinct().sorted().toArray(String[]::new);
        if (codes.length == 0 || !java.util.Arrays.stream(codes).allMatch(IsoCountries::valid)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_COUNTRIES", "Chọn ít nhất một quốc gia hợp lệ.");
        }
        return codes;
    }
}
