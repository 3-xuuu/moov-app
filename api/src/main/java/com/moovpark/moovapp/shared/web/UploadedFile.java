package com.moovpark.moovapp.shared.web;

import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartRequest;
import org.springframework.web.util.WebUtils;

import java.util.List;

/**
 * Lấy file từ request multipart SAU khi controller đã kiểm tra quyền và giới hạn tần suất. Với
 * {@code spring.servlet.multipart.resolve-lazily=true}, Tomcat chỉ ghi file ra đĩa tạm khi {@code getFile} được gọi, không
 * phải lúc request vào. Nếu controller khai {@code @RequestParam MultipartFile}, Spring phân tích (và ghi tới 21MB ra đĩa)
 * TRƯỚC khi thân method chạy, nên người chưa phải thành viên, hoặc người đã hết hạn mức, vẫn bắt VM ghi đĩa.
 */
public final class UploadedFile {

    private UploadedFile() {
    }

    /** @throws ApiException 400 {@code HTTP_400} nếu request không phải multipart hoặc thiếu phần {@code name} */
    public static MultipartFile require(HttpServletRequest request, String name) {
        // getNativeRequest: tới lúc vào controller, request thường đã bị Spring Security bọc (dùng chung cách tìm của
        // Spring cho @RequestParam MultipartFile). instanceof trực tiếp sẽ hụt trong MockMvc.
        MultipartRequest multipart = WebUtils.getNativeRequest(request, MultipartRequest.class);
        MultipartFile file = multipart == null ? null : multipart.getFile(name);
        if (file == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "HTTP_400", "Yêu cầu phải là multipart/form-data kèm file.");
        }
        return file;
    }

    /**
     * Phần JSON đi cùng file được đọc cả vào heap: trần multipart đủ lớn cho giáo án (400MB) nên phải chặn riêng.
     *
     * @throws ApiException 400 {@code INVALID_REQUEST}
     */
    public static void requireSmallJson(MultipartFile part) {
        if (part.getSize() > MAX_JSON_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Phần request quá lớn.");
        }
    }

    /** 200.000 ký tự chữ dán (mỗi ký tự tối đa 6 byte khi JSON escape) cùng các ô còn lại vẫn lọt. */
    private static final long MAX_JSON_BYTES = 2L * 1024 * 1024;

    /** Mọi phần {@code name} (upload nhiều file), cùng lỗi và cùng luật gọi SAU kiểm quyền như {@link #require}. */
    public static List<MultipartFile> requireAll(HttpServletRequest request, String name) {
        MultipartRequest multipart = WebUtils.getNativeRequest(request, MultipartRequest.class);
        List<MultipartFile> files = multipart == null ? List.of() : multipart.getFiles(name);
        if (files.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "HTTP_400", "Yêu cầu phải là multipart/form-data kèm file.");
        }
        return files;
    }
}
