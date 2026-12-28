package com.moovpark.moovapp.certificate.internal;

import com.moovpark.moovapp.learning.ExamWritings;
import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.staff.StaffNotices;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.learning.Capstones;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.staff.CenterRole;
import com.moovpark.moovapp.staff.StaffMembers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Cứ 30 phút gộp các bài dự án mới nộp và yêu cầu chứng chỉ mới thành MỘT thư cho người phải xử lý: giáo viên nhận số dự án chờ chấm, chủ trung tâm nhận cả số yêu cầu chờ duyệt. Mỗi bài chỉ
 * báo một lần; thư chỉ có số lượng, không có tên học sinh. Hai instance không gửi trùng nhờ khoá advisory. Cùng lượt ghi thông báo chuông
 * cho nhân sự (Nhóm 17), thêm bài viết của đề thi chờ chấm.
 */
@Component
class ReviewDigestJob {

    private static final Logger log = LoggerFactory.getLogger(ReviewDigestJob.class);
    private static final long LOCK_KEY = 0x6D6F6F765F726576L;

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final Capstones capstones;
    private final CertificateService certificates;
    private final CenterLookup centers;
    private final StaffMembers staff;
    private final ExamWritings writings;
    private final StaffNotices notices;
    private final EmailOutbox outbox;
    private final AppUrls urls;
    private final boolean enabled;

    ReviewDigestJob(JdbcClient jdbc, TransactionTemplate tx, Capstones capstones, CertificateService certificates, CenterLookup centers, StaffMembers staff, ExamWritings writings,
                    StaffNotices notices, EmailOutbox outbox, AppUrls urls,
                    @Value("${moovapp.certificate.review-digest-enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.capstones = capstones;
        this.certificates = certificates;
        this.centers = centers;
        this.staff = staff;
        this.writings = writings;
        this.notices = notices;
        this.outbox = outbox;
        this.urls = urls;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "PT30M", initialDelayString = "PT5M")
    void scheduled() {
        if (!enabled) {
            return;
        }
        try {
            runOnce();
        } catch (RuntimeException e) {
            // Giao dịch đã rollback: dấu "đã báo" cũng mất, lượt sau gửi lại.
            log.warn("Gửi thư việc chờ duyệt lỗi", e);
        }
    }

    /** @return số thư đã xếp vào hàng đợi */
    int runOnce() {
        Integer sent = tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
            return locked ? send() : 0;
        });
        return sent == null ? 0 : sent;
    }

    private int send() {
        Map<UUID, Integer> projects = capstones.claimUnannounced();
        Map<UUID, Integer> requests = certificates.claimUnannouncedRequests();
        Map<UUID, Integer> texts = writings.claimUnannounced();
        Set<UUID> waiting = new HashSet<>(projects.keySet());
        waiting.addAll(requests.keySet());
        waiting.addAll(texts.keySet());
        Map<UUID, List<StaffMembers.ReviewerContact>> reviewers = staff.reviewerContacts(waiting);
        int sent = 0;
        for (UUID centerId : waiting) {
            CenterLookup.CenterRef center = centers.findById(centerId).filter(CenterLookup.CenterRef::active).orElse(null);
            if (center == null) {
                continue;
            }
            // Chuông đi cùng lượt với thư. Bài viết chờ chấm chỉ báo trên chuông, không gửi thư.
            notices.toTeamGrouped(centerId, StaffInbox.Kind.CAPSTONE_WAITING, projects.getOrDefault(centerId, 0));
            notices.toOwnerGrouped(centerId, StaffInbox.Kind.CERTIFICATE_WAITING, requests.getOrDefault(centerId, 0));
            notices.toTeamGrouped(centerId, StaffInbox.Kind.WRITING_WAITING, texts.getOrDefault(centerId, 0));
            for (StaffMembers.ReviewerContact reviewer : reviewers.getOrDefault(centerId, List.of())) {
                int capstoneCount = projects.getOrDefault(centerId, 0);
                int requestCount = reviewer.role() == CenterRole.OWNER ? requests.getOrDefault(centerId, 0) : 0;
                if (capstoneCount == 0 && requestCount == 0) {
                    continue;
                }
                Map<String, Object> params = new LinkedHashMap<>();
                params.put("centerName", center.name());
                params.put("capstones", capstoneCount);
                params.put("requests", requestCount);
                params.put("capstonesUrl", urls.center(center.slug(), "/admin/capstones"));
                params.put("certificatesUrl", urls.center(center.slug(), "/admin/certificates"));
                outbox.enqueue(reviewer.email(), EmailOutbox.CENTER_REVIEW_TEMPLATE, UiLanguages.normalize(reviewer.locale()), params);
                sent++;
            }
        }
        return sent;
    }
}
