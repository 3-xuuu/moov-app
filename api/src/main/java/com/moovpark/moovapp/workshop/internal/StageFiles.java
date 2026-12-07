package com.moovpark.moovapp.workshop.internal;

import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.InputStream;

/** Phát file {@code .sb3} ra response: loại cố định, không cho trình duyệt đoán, không chạy được nếu ai mở thẳng, không cache chung. */
final class StageFiles {

    private StageFiles() {
    }

    static void write(HttpServletResponse response, StageProjectService.ProjectFile file, String filename) throws IOException {
        try (InputStream stream = file.stream()) {
            response.setContentType("application/octet-stream");
            response.setContentLengthLong(file.sizeBytes());
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader("Content-Security-Policy", "sandbox; default-src 'none'");
            response.setHeader("Cache-Control", "private, no-store");
            // Tên file do server đặt (không lấy từ người dùng).
            response.setHeader("Content-Disposition", "attachment; filename=\"" + filename + "\"");
            stream.transferTo(response.getOutputStream());
        }
    }
}
