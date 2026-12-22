package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.code.CodeLedgerRefs;
import com.moovpark.moovapp.credit.CreditQuery;
import com.moovpark.moovapp.credit.CreditQuery.EntryType;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.StaffMembers;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Sổ credit cho trung tâm (màn Ví &amp; Thanh toán, Figma V5-02). Chỉ GHÉP: dòng sổ từ {@code credit}, nhãn lô và số thứ tự
 * mã từ {@code code}, tên người thao tác từ {@code staff}, người tạo đơn nạp từ bảng {@code topup_orders} của module này.
 * Số câu SELECT cố định (tối đa 7) dù trang dài bao nhiêu.
 */
@Service
class WalletService {

    /**
     * Một dòng sổ đã ghép chi tiết. Trường chỉ có giá trị theo loại dòng.
     *
     * @param batchId   lô của dòng tạo lô, hoặc lô chứa mã của dòng hoàn huỷ
     * @param codeSeq   số thứ tự của mã bị huỷ trong lô (không bao giờ là chính mã)
     * @param orderId   đơn nạp của dòng TOPUP
     * @param note      lý do Moov ghi khi cộng trừ tay
     * @param byMoov    dòng do Moov cộng trừ tay: giao diện ghi "Moov", không lộ tên nhân sự Moov
     * @param actorName tên nhân sự của trung tâm đã thao tác (dòng TOPUP: người tạo đơn), null nếu không biết
     */
    record LedgerRow(long id, EntryType type, int delta, int balanceAfter, Instant createdAt, UUID batchId, String batchLabel,
                     String courseTitle, Integer quantity, Integer codeSeq, UUID orderId, String note, boolean byMoov,
                     String actorName) {
    }

    private final CreditQuery credits;
    private final CodeLedgerRefs codeRefs;
    private final StaffMembers staff;
    private final JdbcClient jdbc;

    WalletService(CreditQuery credits, CodeLedgerRefs codeRefs, StaffMembers staff, JdbcClient jdbc) {
        this.credits = credits;
        this.codeRefs = codeRefs;
        this.staff = staff;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public PageResponse<LedgerRow> ledger(UUID centerId, EntryType type, Paging paging) {
        CreditQuery.LedgerPage page = credits.ledger(centerId, type, paging.size(), paging.offset());

        Set<UUID> batchIds = new HashSet<>();
        Set<UUID> codeIds = new HashSet<>();
        Set<UUID> orderIds = new HashSet<>();
        Set<UUID> actorIds = new HashSet<>();
        for (CreditQuery.Entry entry : page.items()) {
            UUID ref = ref(entry);
            switch (entry.type()) {
                case CODE_ISSUE -> addIfPresent(batchIds, ref);
                case CODE_CANCEL_REFUND -> addIfPresent(codeIds, ref);
                case TOPUP -> addIfPresent(orderIds, ref);
                case MANUAL_ADJUST -> {
                    // Người thao tác là nhân sự Moov: không tra tên.
                    continue;
                }
                // Đổi từ doanh thu AI (B17): không có tham chiếu hay người thao tác để tra.
                case AI_REVENUE -> {
                    continue;
                }
                // Giọng đọc AI: tên khoá nằm ngay trong dòng sổ, chỉ cần tra tên người xác nhận.
                case AI_VOICE, AI_VOICE_REFUND -> { }
                // Gói nâng hạn mức: số gói nằm ngay trong dòng sổ.
                case AI_PACK, STORAGE_PACK -> { }
            }
            addIfPresent(actorIds, entry.actorStaffId());
        }
        Map<UUID, UUID> orderCreators = orderCreators(centerId, orderIds);
        actorIds.addAll(orderCreators.values());
        CodeLedgerRefs.Refs refs = codeRefs.refs(centerId, batchIds, codeIds);
        Map<UUID, String> names = staff.names(centerId, actorIds);

        List<LedgerRow> rows = page.items().stream().map(entry -> row(entry, refs, orderCreators, names)).toList();
        return new PageResponse<>(rows, paging.page(), paging.size(), page.total());
    }

    private static LedgerRow row(CreditQuery.Entry entry, CodeLedgerRefs.Refs refs, Map<UUID, UUID> orderCreators,
                                 Map<UUID, String> names) {
        UUID ref = ref(entry);
        UUID batchId = null;
        String batchLabel = null;
        String courseTitle = null;
        Integer quantity = null;
        Integer codeSeq = null;
        UUID orderId = null;
        UUID actor = entry.actorStaffId();
        switch (entry.type()) {
            case CODE_ISSUE -> {
                CodeLedgerRefs.BatchRef batch = ref == null ? null : refs.batches().get(ref);
                if (batch != null) {
                    batchId = batch.batchId();
                    batchLabel = batch.label();
                    courseTitle = batch.courseTitle();
                    quantity = batch.quantity();
                }
            }
            case CODE_CANCEL_REFUND -> {
                CodeLedgerRefs.CodeRef code = ref == null ? null : refs.codes().get(ref);
                if (code != null) {
                    batchId = code.batchId();
                    batchLabel = code.batchLabel();
                    courseTitle = code.courseTitle();
                    codeSeq = code.seq();
                }
            }
            case TOPUP -> {
                orderId = ref;
                actor = ref == null ? null : orderCreators.get(ref);
            }
            case MANUAL_ADJUST -> actor = null;
            case AI_REVENUE -> actor = null;
            case AI_VOICE, AI_VOICE_REFUND -> courseTitle = entry.note();
            case AI_PACK, STORAGE_PACK -> quantity = Integer.valueOf(entry.note());
        }
        boolean byMoov = entry.type() == EntryType.MANUAL_ADJUST;
        return new LedgerRow(entry.id(), entry.type(), entry.delta(), entry.balanceAfter(), entry.createdAt(), batchId,
                batchLabel, courseTitle, quantity, codeSeq, orderId, byMoov ? entry.note() : null, byMoov,
                actor == null ? null : names.get(actor));
    }

    /** Người tạo từng đơn nạp, chỉ đơn của trung tâm này. */
    private Map<UUID, UUID> orderCreators(UUID centerId, Set<UUID> orderIds) {
        Map<UUID, UUID> creators = new HashMap<>();
        if (orderIds.isEmpty()) {
            return creators;
        }
        jdbc.sql("SELECT id, created_by FROM topup_orders WHERE center_id = :center AND id IN (:ids)")
                .param("center", centerId).param("ids", orderIds)
                .query((rs, i) -> creators.put(rs.getObject("id", UUID.class), rs.getObject("created_by", UUID.class)))
                .list();
        return creators;
    }

    /** ref_id của các loại dòng có tham chiếu luôn là uuid (LedgerService ghi); dòng Moov cộng tay không có. */
    private static UUID ref(CreditQuery.Entry entry) {
        return entry.refId() == null ? null : UUID.fromString(entry.refId());
    }

    private static void addIfPresent(Set<UUID> ids, UUID id) {
        if (id != null) {
            ids.add(id);
        }
    }
}
