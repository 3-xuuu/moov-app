package com.moovpark.moovapp.code.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Semaphore;

/**
 * Tải Excel và PDF thẻ QR của một lô mã (Câu 14). TEACHER tải được: giáo viên là người phát mã cho phụ huynh.
 *
 * <p>Plan mục 4.12 cho code engine xuất file ngay trong request thay vì job nền; không cần GCS. Job nền chỉ dành cho báo
 * cáo lớn (tuần 6). File được dựng vào bộ nhớ khi đang giữ quyền chạy, trả quyền rồi mới ghi ra mạng: client đọc chậm
 * không giữ được quyền của cả instance. Mã là bí mật nên mỗi lần tải có nhật ký {@code code.export} và response
 * không được cache.</p>
 */
@RestController
@RequestMapping("/api/admin/code-batches/{batchId}")
class CodeExportController {

    /** Cũng là hạn mức xem danh sách mã bản rõ (CodeAdminController): mã là bí mật, xem hay tải đều tính một lượt. */
    // Dựng PDF tốn CPU và RAM trên VM 1 vCPU (AGENTS.md, mục Hiệu năng). Giới hạn trong từng instance api là đủ: nó
    // chỉ bảo vệ chính instance đó khỏi hết RAM, không phải một bộ đếm nghiệp vụ nên không cần nằm trong DB.
    private static final Semaphore PDF_SLOTS = new Semaphore(1);
    // Excel nhẹ hơn nhiều (tối đa 10.000 dòng chữ, cỡ vài MB) nhưng vẫn nạp cả lô vào RAM, nên cũng có trần song song.
    private static final Semaphore EXCEL_SLOTS = new Semaphore(4);
    // Trần kỹ thuật của một file PDF; setting code.max_per_batch có thể nâng tới 10.000 mã. Quá trần thì dùng Excel.
    private static final int PDF_MAX_CARDS = 2_000;

    private static final String PDF = "application/pdf";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final CenterAccess access;
    private final CodeBatchService batches;
    private final CodeExportWriter writer;
    private final RateLimiter limiter;
    private final PlatformSettings settings;

    CodeExportController(CenterAccess access, CodeBatchService batches, CodeExportWriter writer, RateLimiter limiter, PlatformSettings settings) {
        this.settings = settings;
        this.access = access;
        this.batches = batches;
        this.writer = writer;
        this.limiter = limiter;
    }

    @GetMapping("/export.xlsx")
    void excel(@PathVariable UUID batchId, HttpServletResponse response) throws IOException {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        limiter.check("code-export:" + context.centerId(), settings.getInt("code.exports_per_center_per_hour"), Duration.ofHours(1));
        byte[] file = build(EXCEL_SLOTS, "Hệ thống đang dựng nhiều file Excel, hãy thử lại sau ít phút.", () -> {
            CodeBatchService.ExportData data = batches.exportData(context.centerId(), batchId, "xlsx", context.staffId());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            writer.writeExcel(data, center(context), out);
            return out.toByteArray();
        });
        send(response, file, XLSX, context, batchId, "xlsx");
    }

    /** Số ký tự tối đa của dòng hướng dẫn trên thẻ (vừa một dòng 7pt trên thẻ rộng ~95mm). */
    static final int INSTRUCTION_MAX = 80;

    /**
     * @param world       in hành tinh của thế giới khoá ở góc thẻ (mặc định không)
     * @param cutLines    viền nét đứt để cắt (mặc định có)
     * @param lang        ngôn ngữ giao diện ({@code vi} mặc định, {@code en}, {@code zh}, {@code fr}, {@code es}, {@code id}) của chữ cố định trên thẻ
     * @param instruction dòng hướng dẫn dưới mã, tối đa {@value #INSTRUCTION_MAX} ký tự; trống là câu mặc định của ngôn ngữ
     */
    @GetMapping("/cards.pdf")
    void cards(@PathVariable UUID batchId, @RequestParam(defaultValue = "false") boolean world,
               @RequestParam(defaultValue = "true") boolean cutLines, @RequestParam(defaultValue = "vi") String lang,
               @RequestParam(required = false) String instruction, HttpServletResponse response) throws IOException {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        // Tham số sai bị từ chối TRƯỚC khi tính hạn mức: lượt không dựng file nào không được tốn lượt xuất của trung tâm.
        if (!UiLanguages.isSupported(lang)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "lang phải là một trong " + String.join(", ", UiLanguages.SUPPORTED) + ".");
        }
        String line = instruction == null ? null : instruction.trim();
        if (line != null && line.codePointCount(0, line.length()) > INSTRUCTION_MAX) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dòng hướng dẫn tối đa " + INSTRUCTION_MAX + " ký tự.");
        }
        limiter.check("code-export:" + context.centerId(), settings.getInt("code.exports_per_center_per_hour"), Duration.ofHours(1));
        CodeExportWriter.PrintOptions options = new CodeExportWriter.PrintOptions(world, cutLines, lang, line);
        byte[] file = build(PDF_SLOTS, "Hệ thống đang dựng một file PDF khác, hãy thử lại sau ít phút.", () -> {
            CodeBatchService.ExportData data = batches.exportData(context.centerId(), batchId, "pdf", context.staffId());
            int printable = CodeExportWriter.printable(data).size();
            if (printable == 0) {
                throw new ApiException(HttpStatus.CONFLICT, "NO_CODES_TO_PRINT", "Lô này không còn mã nào dùng được để in.");
            }
            if (printable > PDF_MAX_CARDS) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "EXPORT_TOO_LARGE", "Lô quá lớn để in một file PDF, hãy tải Excel.");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            writer.writePdf(data, center(context), options, out);
            return out.toByteArray();
        });
        send(response, file, PDF, context, batchId, "pdf");
    }

    @FunctionalInterface
    private interface Builder {
        byte[] build() throws IOException;
    }

    /** Dựng file khi đang giữ quyền, trả quyền ngay khi xong. Việc ghi ra mạng nằm ngoài quyền này. */
    private static byte[] build(Semaphore slots, String busyMessage, Builder builder) throws IOException {
        if (!slots.tryAcquire()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "EXPORT_BUSY", busyMessage);
        }
        try {
            return builder.build();
        } finally {
            slots.release();
        }
    }

    private static void send(HttpServletResponse response, byte[] file, String contentType, CenterAccess.Context context,
                             UUID batchId, String extension) throws IOException {
        begin(response, contentType, context, batchId, extension);
        response.setContentLength(file.length);
        response.getOutputStream().write(file);
    }

    /** Header đặt sau khi mọi kiểm tra đã qua: lỗi nghiệp vụ còn trả được JSON {@code ProblemDetail}. */
    private static void begin(HttpServletResponse response, String contentType, CenterAccess.Context context, UUID batchId, String extension) {
        response.setContentType(contentType);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        // Tên file chỉ có chữ, số, gạch: slug và id đã bị ràng buộc, không cần mã hoá.
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename("ma-kich-hoat-" + context.slug() + "-" + batchId.toString().substring(0, 8) + "." + extension).build().toString());
    }

    private static CodeExportWriter.Center center(CenterAccess.Context context) {
        return new CodeExportWriter.Center(context.name(), context.slug(), context.timezone());
    }
}
