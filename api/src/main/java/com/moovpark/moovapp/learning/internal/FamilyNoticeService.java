package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.CourseCatalog;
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
    private final StudentEnrollments enrollments;
    private final CourseCatalog catalog;

    FamilyNoticeService(InAppNotifications inApp, EmailOutbox outbox, ParentContacts parents, StudentMailAddresses accounts, CenterLookup centers, AppUrls urls,
                        StudentEnrollments enrollments, CourseCatalog catalog) {
        this.enrollments = enrollments;
        this.catalog = catalog;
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
        String original = courseTitle == null ? "" : courseTitle;
        // Chuông và thư về chứng chỉ phải gọi đúng tên in trên chứng chỉ.
        String course = isCertificate(kind) ? original : enrollments.courseTitles(studentId, centerId, List.of(courseId)).getOrDefault(courseId, original);
        boolean fresh = inApp.push(studentId, centerId, kind, Map.of("courseId", courseId.toString(), "courseTitle", course), dedupeKey);
        if (fresh && mail) {
            email(studentId, centerId, courseId, original, kind);
        }
    }

    private static boolean isCertificate(InAppNotifications.Kind kind) {
        return kind.name().startsWith("CERTIFICATE_");
    }

    /** Thư tới email riêng của phụ huynh; chưa có thì email tài khoản học sinh (của gia đình). Không chứa điểm, nhận xét hay tên bé. */
    private void email(UUID studentId, UUID centerId, UUID courseId, String original, InAppNotifications.Kind kind) {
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
        boolean certificate = isCertificate(kind);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("kind", kind.name());
        CourseCatalog.Localized course = certificate ? null : catalog.publishedTexts(List.of(courseId)).get(courseId);
        params.put("courseTitle", course == null ? original : course.title(UiLanguages.normalize(locale)));
        params.put("centerName", center.name());
        params.put("openUrl", urls.student(center.slug(), certificate ? "/parent" : "/courses/" + courseId));
        outbox.enqueue(to, EmailOutbox.FAMILY_PROGRESS_TEMPLATE, UiLanguages.normalize(locale), EmailOutbox.branded(params, centers.hidesMoovBadge(centerId)));
    }
}
