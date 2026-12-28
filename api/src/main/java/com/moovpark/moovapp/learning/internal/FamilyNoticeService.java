package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.learning.FamilyNotices;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.notification.InAppNotifications;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.student.ParentContacts;
import com.moovpark.moovapp.student.StudentMailAddresses;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
class FamilyNoticeService implements FamilyNotices {

    private final InAppNotifications inApp;
    private final EmailOutbox outbox;
    private final ParentContacts parents;
    private final StudentMailAddresses accounts;
    private final CenterLookup centers;
    private final AppUrls urls;

    FamilyNoticeService(InAppNotifications inApp, EmailOutbox outbox, ParentContacts parents, StudentMailAddresses accounts, CenterLookup centers, AppUrls urls) {
        this.inApp = inApp;
        this.outbox = outbox;
        this.parents = parents;
        this.accounts = accounts;
        this.centers = centers;
        this.urls = urls;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void tell(UUID studentId, UUID centerId, UUID courseId, String courseTitle, InAppNotifications.Kind kind, String dedupeKey, boolean mail) {
        String course = courseTitle == null ? "" : courseTitle;
        boolean fresh = inApp.push(studentId, centerId, kind, Map.of("courseId", courseId.toString(), "courseTitle", course), dedupeKey);
        if (fresh && mail) {
            email(studentId, centerId, courseId, course, kind);
        }
    }

    /** Thư tới email riêng của phụ huynh; chưa có thì email tài khoản học sinh (của gia đình). Không chứa điểm, nhận xét hay tên bé. */
    private void email(UUID studentId, UUID centerId, UUID courseId, String course, InAppNotifications.Kind kind) {
        CenterLookup.CenterRef center = centers.findById(centerId).orElse(null);
        if (center == null) {
            return;
        }
        String to;
        String locale;
        ParentContacts.Recipient parent = parents.recipients(List.of(studentId)).get(studentId);
        if (parent != null) {
            to = parent.email();
            locale = parent.locale();
        } else {
            StudentMailAddresses.Recipient account = accounts.forEmail(List.of(studentId)).get(studentId);
            if (account == null) {
                return;
            }
            to = account.email();
            locale = account.locale();
        }
        boolean certificate = kind.name().startsWith("CERTIFICATE_");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("kind", kind.name());
        params.put("courseTitle", course);
        params.put("centerName", center.name());
        params.put("openUrl", urls.student(center.slug(), certificate ? "/parent" : "/courses/" + courseId));
        outbox.enqueue(to, EmailOutbox.FAMILY_PROGRESS_TEMPLATE, UiLanguages.normalize(locale), EmailOutbox.branded(params, centers.hidesMoovBadge(centerId)));
    }
}
