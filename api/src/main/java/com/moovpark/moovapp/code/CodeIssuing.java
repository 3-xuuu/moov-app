package com.moovpark.moovapp.code;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Tạo mã kích hoạt từ một nguồn KHÔNG phải nhân viên trung tâm: hiện là đơn mua khoá của cửa hàng (module {@code shop}, Nhóm 11).
 * Module {@code code} không biết gì về sản phẩm hay đơn: nó nhận danh sách khoá, thời hạn và một khoá chống trùng.
 *
 * <p>Khác {@code CodeBatchService.create} (nhân viên tạo lô): lô ra từ đây không có người tạo ({@code created_by} trống, ghi
 * {@code source_ref}), luôn có đúng một mã, và có thể gồm nhiều khoá (Combo): kích hoạt mã cấp quyền học cho cả các khoá.</p>
 */
public interface CodeIssuing {

    /**
     * @param courseIds    khoá của mã, không rỗng, không trùng; khoá đầu là khoá chính (hiện ở danh sách lô). Mọi khoá phải dùng được
     *                     ở trung tâm (khoá của trung tâm hoặc khoá kho đã gắn)
     * @param requestId    khoá chống trùng theo trung tâm: gọi lại cùng giá trị trả đúng mã đã tạo, không tạo mã thứ hai, không trừ credit lần nữa
     * @param sourceRef    nguồn để truy vết, ví dụ {@code shop-order:<id>}
     * @param chargeCredit true thì trừ credit theo bảng giá mã của trung tâm (cộng theo từng khoá); false thì lô ghi 0 credit
     * @param aiBuddyIncluded gói kèm AI Buddy (K4c): quyền học tạo từ mã này mang cờ; @param aiBuddyDailyCap trần ngày của gói, null là theo setting
     * @param trial mã học thử: quyền học nó cấp không tính là "đã có khoá" ({@link StudentEnrollments#requireNotHeld}), em vẫn mua được gói trả tiền của khoá đó
     */
    record Request(UUID centerId, List<UUID> courseIds, int durationMonths, UUID requestId, String label, String sourceRef, boolean chargeCredit,
                   boolean aiBuddyIncluded, Integer aiBuddyDailyCap, boolean trial) {

        /** Mã không kèm AI Buddy (K4c: cờ và trần ngày đi theo mã tới quyền học của MỌI khoá của mã, như {@code language} V84 đi tới quyền học). */
        public Request(UUID centerId, List<UUID> courseIds, int durationMonths, UUID requestId, String label, String sourceRef, boolean chargeCredit) {
            this(centerId, courseIds, durationMonths, requestId, label, sourceRef, chargeCredit, false, null, false);
        }
    }

    /**
     * @param code    mã dạng hiển thị XXXX-XXXX-XXXX-XXXX
     * @param created false nếu là lần gọi lặp cùng {@code requestId}
     */
    record Issued(UUID batchId, UUID codeId, String code, boolean created) {
    }

    /**
     * Phải chạy trong transaction của người gọi (khoá dòng trung tâm, ghi sổ credit và tạo mã cùng một transaction).
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 404 {@code COURSE_NOT_FOUND}, 409 {@code CENTER_NOT_ACTIVE},
     *                                                       {@code CODE_ISSUING_BLOCKED}, {@code CREDIT_INSUFFICIENT}, 409 {@code IDEMPOTENCY_KEY_REUSED}
     */
    Issued issueOne(Request request);

    /**
     * Như {@link #issueOne} rồi kích hoạt luôn mã cho {@code studentId} (nâng cấp lên Combo, Nhóm 11 K4a): mọi khoá của mã có hạn tối thiểu là bây giờ cộng
     * số tháng của mã; khoá em đang có hạn dài hơn thì giữ hạn đó (KHÔNG cộng dồn như kích hoạt bằng mã). Em phải đã có hồ sơ ở trung tâm (đã có khoá ở đây).
     * Lần gọi lặp (cùng {@code requestId}) trả mã đã tạo, không kích hoạt lại.
     */
    Issued issueAndActivate(Request request, UUID studentId);

    /** Mã của {@code codeId} dạng hiển thị, CHỈ khi còn AVAILABLE (chưa kích hoạt, chưa huỷ) và thuộc trung tâm này. */
    Optional<String> availableCode(UUID centerId, UUID codeId);

    /**
     * Credit sẽ trừ cho một mã gồm các khoá này ở trung tâm này, thời hạn này (cộng theo từng khoá, như {@link #issueOne} khi
     * {@code chargeCredit}). Cửa hàng hỏi trước khi nhận tiền để không thu tiền của một đơn mà trung tâm không đủ credit tạo mã.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 404 {@code COURSE_NOT_FOUND} nếu có khoá không dùng được ở trung tâm
     */
    int creditCost(UUID centerId, List<UUID> courseIds, int durationMonths);

    /** Trong các mã này, mã nào KHÔNG còn dùng được (đã kích hoạt, đã huỷ hay hết hạn). Một câu SELECT; mã không thuộc trung tâm thì bỏ qua. */
    java.util.Set<UUID> unavailable(UUID centerId, java.util.Collection<UUID> codeIds);

    /** Khoá chống trùng của lô cho nguồn này: lô đã tạo cho {@code requestId} và mã của nó, nếu có. */
    Optional<Issued> find(UUID centerId, UUID requestId);
}
