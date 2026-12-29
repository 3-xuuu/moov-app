package com.moovpark.moovapp.shared.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Mọi lỗi trả về dạng {@code ProblemDetail} (RFC 7807) kèm trường {@code code}.
 * Lỗi của Spring MVC (sai method, thiếu tham số, JSON hỏng, 404...) do lớp cha lo, ở đây chỉ thêm {@code code}.
 * Lỗi lạ trả 500 chung chung kèm mã hỗ trợ {@code ref}; stack trace chỉ nằm trong log, ở đúng dòng có mã đó.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Bỏ 0, O, 1, I, L: người dùng đọc mã qua điện thoại hay chép từ ảnh. */
    private static final String REF_CHARS = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final int REF_LENGTH = 8;

    @ExceptionHandler(ApiException.class)
    public ProblemDetail handleApi(ApiException ex) {
        ProblemDetail problem = problem(ex.status(), ex.code(), ex.getMessage());
        if (!ex.details().isEmpty()) {
            problem.setProperty("details", ex.details());
        }
        return problem;
    }

    /**
     * Gửi JSON (hay không gửi gì) tới endpoint upload là lỗi của client, không phải lỗi hệ thống. File quá lớn
     * ({@code MaxUploadSizeExceededException}, cũng là một MultipartException) có handler cụ thể hơn ở lớp cha: 413.
     */
    @ExceptionHandler(MultipartException.class)
    public ProblemDetail handleMultipart(MultipartException ex) {
        return problem(HttpStatus.BAD_REQUEST, "HTTP_400", "Yêu cầu phải là multipart/form-data kèm file.");
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex) {
        String ref = newRef();
        log.error("Unhandled exception ref={}", ref, ex);
        ProblemDetail problem = problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Lỗi hệ thống.");
        problem.setProperty("ref", ref);
        return problem;
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail body = problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dữ liệu không hợp lệ.");
        List<FieldViolation> fields = ex.getBindingResult().getFieldErrors().stream()
                .map(GlobalExceptionHandler::toViolation)
                .toList();
        body.setProperty("fields", fields);
        return ResponseEntity.badRequest().headers(headers).body(body);
    }

    /** Mọi lỗi MVC còn lại đi qua đây: thêm {@code code} dạng {@code HTTP_<status>}. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail detail) {
            detail.setProperty("code", "HTTP_" + statusCode.value());
        }
        return response;
    }

    /** Mã ngẫu nhiên, không lấy gì từ exception hay request. Chỉ để tìm dòng log, không phải bí mật. */
    private static String newRef() {
        StringBuilder ref = new StringBuilder(REF_LENGTH);
        ThreadLocalRandom.current().ints(REF_LENGTH, 0, REF_CHARS.length()).forEach(i -> ref.append(REF_CHARS.charAt(i)));
        return ref.toString();
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }

    private static FieldViolation toViolation(FieldError error) {
        return new FieldViolation(error.getField(), error.getDefaultMessage());
    }

    public record FieldViolation(String field, String message) {
    }
}
