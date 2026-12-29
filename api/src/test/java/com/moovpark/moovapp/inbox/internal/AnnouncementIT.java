package com.moovpark.moovapp.inbox.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thông báo tự soạn (Nhóm 17, N3): ai nhận (quan trọng nhất: chữ tới trẻ em), ai được gửi và thu hồi, luật chữ, hạn mức ngày và gửi lặp,
 * job gửi theo mẻ khi lỗi giữa chừng và khi bị thu hồi lúc đang gửi.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AnnouncementIT {

    private static final String CENTER = "/api/admin/announcements";
    private static final String MOOV = "/api/moov-admin/announcements";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    AnnouncementSender sender;
    @Autowired
    DataSource dataSource;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    UUID centerA;
    UUID centerB;
    UUID moovCenter;
    UUID ownerAId;
    UUID teacherAId;
    UUID ownerBId;
    UUID teacherBId;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    UUID courseA;
    UUID courseB;
    UUID library;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        staff = new StaffFixtures(mvc, jdbc, encoder);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        moovCenter = jdbc.queryForObject("SELECT id FROM centers WHERE kind = 'MOOV'", UUID.class);
        ownerAId = staff.createStaff("owner-a@example.com", "NONE");
        teacherAId = staff.createStaff("teacher-a@example.com", "NONE");
        ownerBId = staff.createStaff("owner-b@example.com", "NONE");
        teacherBId = staff.createStaff("teacher-b@example.com", "NONE");
        staff.addMember(centerA, ownerAId, "OWNER", "ACTIVE");
        staff.addMember(centerA, teacherAId, "TEACHER", "ACTIVE");
        staff.addMember(centerB, ownerBId, "OWNER", "ACTIVE");
        staff.addMember(centerB, teacherBId, "TEACHER", "ACTIVE");
        ownerA = staff.login("owner-a@example.com");
        teacherA = staff.login("teacher-a@example.com");
        ownerB = staff.login("owner-b@example.com");
        courseA = course(centerA, ownerAId, "Starters A");
        courseB = course(centerB, ownerBId, "Starters B");
        library = course(moovCenter, ownerAId, "Thư viện Moov");
        addToApp(centerA, library, ownerAId);
        addToApp(centerB, library, ownerBId);
    }

    @AfterEach
    void cleanUp() {
        jdbc.execute("DROP TRIGGER IF EXISTS test_announcement ON student_notifications");
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '5' WHERE key = 'announcement.center_per_day'");
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'announcement.moov_per_day'");
    }

    // ── Người nhận ────────────────────────────────────────────────────────────

    @Test
    void onlyStudentsWithLiveAccessAtTheSendingCenterReceive() throws Exception {
        UUID anna = student("anna");
        enroll(anna, centerA, courseA);
        enroll(anna, centerA, library);
        UUID expired = student("expired");
        enroll(expired, centerA, courseA, "now() - interval '1 minute'");
        UUID otherCourse = student("other-course");
        enroll(otherCourse, centerA, library);
        // Học khoá thư viện Moov qua trung tâm B: trung tâm A không được với tới.
        UUID atB = student("at-b");
        enroll(atB, centerB, library);
        enroll(atB, centerB, courseB);
        // Hết hạn ở A nhưng còn hạn ở B.
        UUID moved = student("moved");
        enroll(moved, centerA, library, "now() - interval '1 minute'");
        enroll(moved, centerB, library);
        // Phụ huynh đã khoá hồ sơ: quyền học và đăng ký đẩy vẫn còn trong DB nhưng máy của em không được hiện gì.
        UUID locked = student("locked");
        enroll(locked, centerA, courseA);
        enroll(locked, centerA, library);
        jdbc.update("UPDATE students SET disabled_at = now() WHERE id = ?", locked);

        audience(ownerA, "a", "CENTER_STUDENTS", null).andExpect(jsonPath("$.recipients").value(2));
        audience(ownerA, "a", "COURSE_STUDENTS", courseA).andExpect(jsonPath("$.recipients").value(1));
        audience(ownerA, "a", "COURSE_STUDENTS", library).andExpect(jsonPath("$.recipients").value(2));

        UUID byCourse = id(send(teacherA, "a", request("COURSE_STUDENTS", library, "Nghỉ học", "Thứ 2/4/6 lớp nghỉ.\nHẹn gặp lại"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.recipients").value(0)));
        // Request chỉ ghi dòng PENDING.
        assertThat(received(byCourse)).isEmpty();
        sender.runOnce();

        assertThat(received(byCourse)).containsExactlyInAnyOrder(anna, otherCourse);
        assertThat(jdbc.queryForList("SELECT DISTINCT center_id FROM student_notifications", UUID.class)).containsExactly(centerA);
        JsonNode params = json.readTree(jdbc.queryForObject("SELECT params::text FROM student_notifications LIMIT 1", String.class));
        assertThat(params.fieldNames()).toIterable().containsExactlyInAnyOrder("announcementId", "title", "body");
        assertThat(params.get("body").asText()).isEqualTo("Thứ 2/4/6 lớp nghỉ.\nHẹn gặp lại");
        list(teacherA, "a").andExpect(jsonPath("$.items[0].status").value("SENT")).andExpect(jsonPath("$.items[0].recipients").value(2))
                .andExpect(jsonPath("$.items[0].courseTitle").value("Thư viện Moov")).andExpect(jsonPath("$.items[0].mine").value(true));

        // Cả trung tâm: em có hai quyền học vẫn một thông báo.
        UUID whole = id(send(ownerA, "a", request("CENTER_STUDENTS", null, "Lịch Tết", "Trung tâm nghỉ Tết")).andExpect(status().isCreated()));
        sender.runOnce();
        assertThat(received(whole)).containsExactlyInAnyOrder(anna, otherCourse);
        list(ownerA, "a").andExpect(jsonPath("$.items[0].recipients").value(2));
    }

    @Test
    void theAudienceMustBeACourseThisCenterCanSee() throws Exception {
        enroll(student("anna"), centerA, courseA);
        UUID notAdded = course(moovCenter, ownerAId, "Chưa thêm");
        for (Map<String, Object> bad : List.of(
                request("COURSE_STUDENTS", courseB, "Tiêu đề", "Nội dung"),
                request("COURSE_STUDENTS", notAdded, "Tiêu đề", "Nội dung"),
                request("COURSE_STUDENTS", UUID.randomUUID(), "Tiêu đề", "Nội dung"),
                request("COURSE_STUDENTS", null, "Tiêu đề", "Nội dung"),
                // Kèm khoá mà chọn cả trung tâm: không lặng lẽ bỏ khoá rồi gửi cho mọi em.
                request("CENTER_STUDENTS", courseA, "Tiêu đề", "Nội dung"),
                request("ALL_CENTERS", null, "Tiêu đề", "Nội dung"),
                request(null, null, "Tiêu đề", "Nội dung"))) {
            send(ownerA, "a", bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ANNOUNCEMENT_AUDIENCE_INVALID"));
            mvc.perform(centerPost(ownerA, "a", "/audience-count", bad)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_AUDIENCE_INVALID"));
        }
        assertThat(count("announcements")).isZero();
    }

    @Test
    void sendingToNobodyIsRefusedAndDoesNotUseTheDailyLimit() throws Exception {
        setting("announcement.center_per_day", 1);
        audience(ownerA, "a", "CENTER_STUDENTS", null).andExpect(jsonPath("$.recipients").value(0));
        send(ownerA, "a", request("CENTER_STUDENTS", null, "Tiêu đề", "Nội dung")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_NO_RECIPIENTS"));
        assertThat(count("announcements")).isZero();
        enroll(student("anna"), centerA, courseA);
        send(ownerA, "a", request("CENTER_STUDENTS", null, "Tiêu đề", "Nội dung")).andExpect(status().isCreated());
    }

    // ── Chữ ───────────────────────────────────────────────────────────────────

    @Test
    void centerTextCarriesNoWayToContactAnyone() throws Exception {
        enroll(student("anna"), centerA, courseA);
        setting("announcement.center_per_day", 50);
        for (String title : new String[]{null, "ab", "   ab  ", "x".repeat(81), "Hai\ndòng", "Có\ttab", "!!!???", "Gọi 0901 234 567", "Vào abc.com",
                "Thư a@b.vn", "Đảo \u202Echữ"}) {
            send(ownerA, "a", request("CENTER_STUDENTS", null, title, "Nội dung")).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_TITLE_INVALID"));
        }
        for (String body : new String[]{null, "ab", "x".repeat(501), "x".repeat(3_000), "Dòng một\nxem http://abc", "Dòng một\n0901.234.567",
                "Gọi số 09012\n34567 nhé", "Nhắn zalo\n090-123\n4567", "Link bit.ly/abc", "Thư: a@b.com", "Có\u0000 rỗng", "Đảo \u202Echữ",
                "Ngắt\u2028dòng", "Gọi 09/01/2345 678", "Gọi 09:01:23:45:67", "Lịch 28/12/2026, zalo 0901 234 567", "18:00 - 19:30 gọi 0901.234.000",
                "Xem 28/12.com", "Gọi 0901\u200d234567"}) {
            send(ownerA, "a", request("CENTER_STUDENTS", null, "Tiêu đề", body)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_BODY_INVALID"));
        }
        assertThat(count("announcements")).isZero();

        // Đếm sau khi cắt khoảng trắng; xuống dòng chuẩn hoá về \n; danh sách ngày, giờ và emoji ghép vẫn gửi được.
        send(ownerA, "a", request("CENTER_STUDENTS", null, "  " + "x".repeat(80) + " \n", "\r\n  Lịch:\r\n- 28/12\r- 29/12\r\n👨‍👩‍👧 " + " "))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.title").value("x".repeat(80)))
                .andExpect(jsonPath("$.body").value("Lịch:\n- 28/12\n- 29/12\n👨‍👩‍👧"));
        send(ownerA, "a", request("CENTER_STUDENTS", null, "abc", "x".repeat(500))).andExpect(status().isCreated());
        // Lịch, khung giờ, năm học, học phí không phải số điện thoại.
        for (String body : new String[]{"Nghỉ Tết 28/12/2026 - 03/01/2027", "Nghỉ 28/12/2026-03/01/2027 nhé", "Học bù 18:00 - 19:30, 28/12", "18:00 - 19:30\n20:00 - 21:30\n8:00 - 9:30",
                "Năm học 2026-2027, 150 em", "Học phí tháng 12: 1.200.000 - 1.500.000", "Break 2026-12-28 to 2027-01-03, 12/28/2026", "Thứ 2/4/6 18:00-19:30, phòng 301"}) {
            send(ownerA, "a", request("CENTER_STUDENTS", null, "Tháng 12: 18:00 - 19:30, 28/12", body)).andExpect(status().isCreated());
        }
        send(ownerA, "a", request("CENTER_STUDENTS", null, "Lịch nghỉ", "Nghỉ các ngày:\n28/12/2026\n29/12/2026\n30/12")).andExpect(status().isCreated());
    }

    // ── Vai trò và hai trung tâm ──────────────────────────────────────────────

    @Test
    void teachersSendOnlyToACourseAndWithdrawOnlyTheirOwn() throws Exception {
        enroll(student("anna"), centerA, courseA);
        send(teacherA, "a", request("CENTER_STUDENTS", null, "Tiêu đề", "Nội dung")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        audience(teacherA, "a", "CENTER_STUDENTS", null).andExpect(status().isForbidden());
        audience(teacherA, "a", "COURSE_STUDENTS", courseA).andExpect(jsonPath("$.recipients").value(1));

        UUID byOwner = id(send(ownerA, "a", request("CENTER_STUDENTS", null, "Của chủ", "Nội dung")));
        UUID byTeacher = id(send(teacherA, "a", request("COURSE_STUDENTS", courseA, "Của cô", "Nội dung")));
        sender.runOnce();

        list(teacherA, "a").andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].canWithdraw").value(true)).andExpect(jsonPath("$.items[1].canWithdraw").value(false));
        withdraw(teacherA, "a", byOwner).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        assertThat(received(byOwner)).hasSize(1);
        withdraw(teacherA, "a", byTeacher).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.canWithdraw").value(false));
        assertThat(received(byTeacher)).isEmpty();
        assertThat(received(byOwner)).hasSize(1);
        withdraw(ownerA, "a", byOwner).andExpect(status().isOk());
        assertThat(received(byOwner)).isEmpty();
    }

    @Test
    void anotherCenterCanNeitherSeeNorWithdraw() throws Exception {
        UUID anna = student("anna");
        enroll(anna, centerA, courseA);
        enroll(student("bea"), centerB, courseB);
        UUID requestId = UUID.randomUUID();
        UUID ofA = id(send(ownerA, "a", request(requestId, "CENTER_STUDENTS", null, "Của A", "Nội dung A")));
        sender.runOnce();

        list(ownerB, "b").andExpect(jsonPath("$.total").value(0));
        withdraw(ownerB, "b", ofA).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ANNOUNCEMENT_NOT_FOUND"));
        assertThat(received(ofA)).containsExactly(anna);
        // Cùng requestId ở trung tâm khác là bản MỚI của họ, không đọc được bản của A.
        UUID ofB = id(send(ownerB, "b", request(requestId, "CENTER_STUDENTS", null, "Của B", "Nội dung B"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.body").value("Nội dung B")));
        assertThat(ofB).isNotEqualTo(ofA);
        // Đăng nhập trung tâm B trên host trung tâm A.
        list(ownerB, "a").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        send(ownerB, "a", request("CENTER_STUDENTS", null, "Chen", "Nội dung")).andExpect(status().isForbidden());
        withdraw(ownerB, "a", ofA).andExpect(status().isForbidden());
        audience(ownerB, "a", "CENTER_STUDENTS", null).andExpect(status().isForbidden());
        // Bản của Moov không nằm trong khu trung tâm, và ngược lại.
        StaffFixtures.Admin admin = staff.newAdmin();
        mvc.perform(get(MOOV).cookie(admin.cookie())).andExpect(jsonPath("$.total").value(0));
        mvc.perform(moovPost(admin.cookie(), "/" + ofA + "/withdraw", null)).andExpect(status().isNotFound());
    }

    @Test
    void theMoovCenterHasNoAnnouncements() throws Exception {
        UUID moovOwner = staff.createStaff("moov-owner@example.com", "NONE");
        jdbc.update("DELETE FROM center_members WHERE center_id = ?", moovCenter);
        staff.addMember(moovCenter, moovOwner, "OWNER", "ACTIVE");
        Cookie cookie = staff.login("moov-owner@example.com");
        String host = "moov.app.moovpark.com";
        mvc.perform(get(CENTER).header("X-Forwarded-Host", host).cookie(cookie)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
        mvc.perform(post(CENTER).header("X-Forwarded-Host", host).header("Origin", StaffFixtures.ORIGIN).cookie(cookie)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request("CENTER_STUDENTS", null, "Tiêu đề", "Nội dung"))))
                .andExpect(status().isNotFound());
    }

    // ── Gửi lặp và hạn mức ────────────────────────────────────────────────────

    @Test
    void theSameRequestIdReturnsTheFirstOneEvenAtTheLimit() throws Exception {
        setting("announcement.center_per_day", 1);
        enroll(student("anna"), centerA, courseA);
        UUID requestId = UUID.randomUUID();
        UUID first = id(send(ownerA, "a", request(requestId, "CENTER_STUDENTS", null, "Bản đầu", "Nội dung")).andExpect(status().isCreated()));
        send(ownerA, "a", request(requestId, "CENTER_STUDENTS", null, "Bản khác", "Nội dung khác")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(first.toString())).andExpect(jsonPath("$.title").value("Bản đầu"));
        send(ownerA, "a", request("CENTER_STUDENTS", null, "Thứ hai", "Nội dung")).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_LIMIT"));
        // Thu hồi không trả lại lượt: gửi rồi thu hồi là cách đẩy thông báo vô hạn tới máy của trẻ.
        withdraw(ownerA, "a", first).andExpect(status().isOk());
        send(ownerA, "a", request("CENTER_STUDENTS", null, "Thứ hai", "Nội dung")).andExpect(status().isTooManyRequests());
        assertThat(count("announcements")).isEqualTo(1);
        // Ngày theo múi giờ trung tâm: bản trước 0 giờ hôm nay không tính.
        jdbc.update("UPDATE announcements SET created_at = date_trunc('day', now() AT TIME ZONE 'Asia/Ho_Chi_Minh') AT TIME ZONE 'Asia/Ho_Chi_Minh'"
                + " - interval '1 second'");
        send(ownerA, "a", request("CENTER_STUDENTS", null, "Thứ hai", "Nội dung")).andExpect(status().isCreated());
        jdbc.update("UPDATE announcements SET created_at = date_trunc('day', now() AT TIME ZONE 'Asia/Ho_Chi_Minh') AT TIME ZONE 'Asia/Ho_Chi_Minh'");
        send(ownerA, "a", request("CENTER_STUDENTS", null, "Thứ ba", "Nội dung")).andExpect(status().isTooManyRequests());
    }

    @Test
    void theLimitAndTheReplayHoldUnderParallelRequests() throws Exception {
        setting("announcement.center_per_day", 3);
        enroll(student("anna"), centerA, courseA);
        List<Integer> statuses = parallel(8, () -> send(ownerA, "a", request("CENTER_STUDENTS", null, "Tiêu đề", "Nội dung"))
                .andReturn().getResponse().getStatus());
        assertThat(statuses).filteredOn(s -> s == 201).hasSize(3);
        assertThat(statuses).filteredOn(s -> s == 429).hasSize(5);
        assertThat(count("announcements")).isEqualTo(3);

        jdbc.update("DELETE FROM announcements");
        Map<String, Object> same = request(UUID.randomUUID(), "CENTER_STUDENTS", null, "Tiêu đề", "Nội dung");
        statuses = parallel(8, () -> send(ownerA, "a", same).andReturn().getResponse().getStatus());
        assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 200).hasSize(7);
        assertThat(count("announcements")).isEqualTo(1);
    }

    // ── Job gửi ───────────────────────────────────────────────────────────────

    @Test
    void batchesContinueFromTheCursorWithoutDuplicates() throws Exception {
        bulkStudents(2_500);
        UUID id = id(send(ownerA, "a", request("CENTER_STUDENTS", null, "Tiêu đề", "Nội dung")));
        assertThat(sender.sendBatch()).isTrue();
        // Instance chết ở đây: một mẻ đã ghi cùng con trỏ.
        assertThat(state(id)).containsEntry("status", "SENDING").containsEntry("recipients", 1_000);
        assertThat(received(id)).hasSize(1_000);
        sender.runOnce();
        assertThat(state(id)).containsEntry("status", "SENT").containsEntry("recipients", 2_500);
        assertThat(received(id)).hasSize(2_500).doesNotHaveDuplicates();
        assertThat(sender.sendBatch()).isFalse();
    }

    @Test
    void recipientsCountsOnlyRowsReallyInserted() throws Exception {
        UUID anna = student("anna");
        enroll(anna, centerA, courseA);
        enroll(student("bea"), centerA, courseA);
        UUID id = id(send(ownerA, "a", request("CENTER_STUDENTS", null, "Tiêu đề", "Nội dung")));
        jdbc.update("INSERT INTO student_notifications (student_id, center_id, kind, dedupe_key) VALUES (?, ?, 'ANNOUNCEMENT', ?)",
                anna, centerA, "announcement:" + id);
        sender.runOnce();
        assertThat(state(id)).containsEntry("status", "SENT").containsEntry("recipients", 1);
    }

    @Test
    void aFailingAnnouncementIsRetriedThenDroppedAndDoesNotBlockOthers() throws Exception {
        bulkStudents(1_500);
        UUID anna = student("anna");
        enroll(anna, centerB, courseB);
        UUID broken = id(send(ownerA, "a", request("CENTER_STUDENTS", null, "Hỏng", "Nội dung")));
        UUID fine = id(send(ownerB, "b", request("CENTER_STUDENTS", null, "Lành", "Nội dung")));
        // Lỗi ở mẻ thứ hai: em cuối theo thứ tự id.
        UUID last = jdbc.queryForObject("SELECT student_id FROM enrollments WHERE center_id = ? ORDER BY student_id DESC LIMIT 1", UUID.class, centerA);
        jdbc.execute("CREATE OR REPLACE FUNCTION test_announcement_fail() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN"
                + " IF NEW.student_id = '" + last + "' THEN RAISE EXCEPTION 'test'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER test_announcement BEFORE INSERT ON student_notifications FOR EACH ROW EXECUTE FUNCTION test_announcement_fail()");

        sender.runOnce();

        assertThat(state(fine)).containsEntry("status", "SENT").containsEntry("recipients", 1);
        // Mẻ đầu còn, mẻ lỗi rollback nguyên, con trỏ đứng yên.
        assertThat(state(broken)).containsEntry("status", "SENDING").containsEntry("recipients", 1_000).containsEntry("attempts", 1);
        assertThat(received(broken)).hasSize(1_000);
        assertThat(sender.sendBatch()).as("đang chờ tới lượt thử lại").isFalse();

        for (int attempt = 2; attempt <= AnnouncementSender.MAX_ATTEMPTS; attempt++) {
            jdbc.update("UPDATE announcements SET next_attempt_at = now() WHERE id = ?", broken);
            assertThat(sender.sendBatch()).isTrue();
        }
        assertThat(state(broken)).containsEntry("status", "FAILED").containsEntry("attempts", AnnouncementSender.MAX_ATTEMPTS);
        jdbc.update("UPDATE announcements SET next_attempt_at = now() WHERE id = ?", broken);
        assertThat(sender.sendBatch()).isFalse();
        // Bản bỏ dở vẫn thu hồi được.
        withdraw(ownerA, "a", broken).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITHDRAWN"));
        assertThat(received(broken)).isEmpty();
    }

    @Test
    void aSuspendedCenterSendsNothing() throws Exception {
        enroll(student("anna"), centerA, courseA);
        UUID id = id(send(ownerA, "a", request("CENTER_STUDENTS", null, "Tiêu đề", "Nội dung")));
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        send(ownerA, "a", request("CENTER_STUDENTS", null, "Tiêu đề", "Nội dung")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CENTER_NOT_ACTIVE"));
        sender.runOnce();
        assertThat(state(id)).containsEntry("status", "FAILED").containsEntry("recipients", 0);
        assertThat(received(id)).isEmpty();
        withdraw(ownerA, "a", id).andExpect(status().isOk());
    }

    // ── Thu hồi ───────────────────────────────────────────────────────────────

    @Test
    void withdrawingRemovesInboxRowsAndUnsentPushesAndNothingIsWrittenAfterwards() throws Exception {
        bulkStudents(1_500);
        UUID anna = student("anna");
        enroll(anna, centerA, courseA);
        jdbc.update("INSERT INTO push_subscriptions (center_id, student_id, endpoint_enc, endpoint_hash, p256dh_enc, auth_enc)"
                + " SELECT center_id, student_id, decode('00', 'hex'), 'hash-' || student_id, decode('00', 'hex'), decode('00', 'hex')"
                + " FROM enrollments WHERE center_id = ?", centerA);
        UUID other = id(send(ownerA, "a", request("COURSE_STUDENTS", courseA, "Bản khác", "Giữ lại")));
        sender.runOnce();
        UUID id = id(send(ownerA, "a", request("CENTER_STUDENTS", null, "Tiêu đề", "Nội dung")));
        sender.sendBatch();
        assertThat(pushes(id)).isEqualTo(1_000);
        // Một thông báo đẩy đã gửi xong: giữ lại.
        jdbc.update("UPDATE push_outbox SET status = 'SENT', sent_at = now() WHERE id = (SELECT id FROM push_outbox WHERE params ->> 'announcementId' = ? LIMIT 1)",
                id.toString());

        withdraw(ownerA, "a", id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.withdrawnAt").isNotEmpty());
        sender.runOnce();

        assertThat(received(id)).isEmpty();
        assertThat(pushes(id)).isEqualTo(1);
        assertThat(received(other)).containsExactly(anna);
        assertThat(pushes(other)).isEqualTo(1);
        assertThat(state(id)).containsEntry("status", "WITHDRAWN").containsEntry("recipients", 1_000);
        withdraw(ownerA, "a", id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITHDRAWN"));

        List<Map<String, Object>> audit = jdbc.queryForList("SELECT action, actor_id, center_id, payload::text AS payload FROM audit_log"
                + " WHERE target_id = ? ORDER BY id", id.toString());
        assertThat(audit).extracting(row -> row.get("action")).containsExactly("announcement.send", "announcement.withdraw");
        assertThat(audit).allSatisfy(row -> {
            assertThat(row.get("actor_id")).isEqualTo(ownerAId);
            assertThat(row.get("center_id")).isEqualTo(centerA);
            assertThat((String) row.get("payload")).doesNotContain("Tiêu đề").doesNotContain("Nội dung");
        });
    }

    @Test
    void withdrawingWhileABatchIsBeingWrittenWaitsForItAndThenRemovesEverything() throws Exception {
        enroll(student("anna"), centerA, courseA);
        enroll(student("bea"), centerA, courseA);
        UUID id = id(send(ownerA, "a", request("CENTER_STUDENTS", null, "Tiêu đề", "Nội dung")));
        // Mẻ gửi dừng giữa câu INSERT, đang giữ khoá dòng thông báo.
        jdbc.execute("CREATE OR REPLACE FUNCTION test_announcement_wait() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN"
                + " PERFORM pg_advisory_xact_lock(424242); RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER test_announcement BEFORE INSERT ON student_notifications FOR EACH ROW EXECUTE FUNCTION test_announcement_wait()");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection gate = dataSource.getConnection(); Statement statement = gate.createStatement()) {
            gate.setAutoCommit(false);
            statement.execute("SELECT pg_advisory_xact_lock(424242)");
            Future<Boolean> batch = pool.submit(sender::sendBatch);
            await(() -> waiting() == 1);
            // Instance thứ hai bỏ qua bản đang được gửi.
            assertThat(sender.sendBatch()).isFalse();
            Future<Integer> withdrawn = pool.submit(() -> withdraw(ownerA, "a", id).andReturn().getResponse().getStatus());
            await(() -> waiting() == 2);
            gate.commit();
            assertThat(batch.get(30, TimeUnit.SECONDS)).isTrue();
            assertThat(withdrawn.get(30, TimeUnit.SECONDS)).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
        assertThat(received(id)).isEmpty();
        assertThat(state(id)).containsEntry("status", "WITHDRAWN").containsEntry("recipients", 2);
    }

    // ── Moov gửi trung tâm ────────────────────────────────────────────────────

    @Test
    void moovReachesTheChosenCentersInBothLanguages() throws Exception {
        UUID disabled = staff.createStaff("disabled@example.com", "NONE");
        staff.addMember(centerA, disabled, "TEACHER", "ACTIVE");
        jdbc.update("UPDATE staff_users SET disabled_at = now() WHERE id = ?", disabled);
        UUID invited = staff.createStaff("invited@example.com", "NONE");
        staff.addMember(centerA, invited, "TEACHER", "INVITED");
        StaffFixtures.Admin admin = staff.newAdmin();

        moovAudience(admin, "CENTERS", List.of(centerA), false).andExpect(jsonPath("$.recipients").value(2)).andExpect(jsonPath("$.centers").value(1));
        moovAudience(admin, "CENTERS", List.of(centerA), true).andExpect(jsonPath("$.recipients").value(1));
        moovAudience(admin, "ALL_CENTERS", null, false).andExpect(jsonPath("$.recipients").value(4)).andExpect(jsonPath("$.centers").value(2));

        Map<String, Object> request = moovRequest("CENTERS", List.of(centerA, centerA), false);
        request.put("body", "Xem tại https://app.moovpark.com/help\nGọi 0901 234 567");
        UUID id = id(mvc.perform(moovPost(admin.cookie(), "", request)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.centers.length()").value(1)).andExpect(jsonPath("$.centers[0].name").value("Center center-a")));
        mvc.perform(moovPost(admin.cookie(), "", request)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString()));
        sender.runOnce();

        assertThat(staffReceived(id)).containsExactlyInAnyOrder(ownerAId + "/" + centerA, teacherAId + "/" + centerA);
        mvc.perform(get(MOOV).cookie(admin.cookie())).andExpect(jsonPath("$.items[0].status").value("SENT"))
                .andExpect(jsonPath("$.items[0].recipients").value(2));
        // Người nhận đọc qua hộp thư nhân sự: đủ hai thứ tiếng để web chọn.
        mvc.perform(get("/api/admin/notifications").header("X-Forwarded-Host", "center-a.app.moovpark.com").cookie(teacherA))
                .andExpect(jsonPath("$.items[0].kind").value("ANNOUNCEMENT"))
                .andExpect(jsonPath("$.items[0].params.announcementId").value(id.toString()))
                .andExpect(jsonPath("$.items[0].params.title").value("Bảo trì"))
                .andExpect(jsonPath("$.items[0].params.body").value("Xem tại https://app.moovpark.com/help\nGọi 0901 234 567"))
                .andExpect(jsonPath("$.items[0].params.titleEn").value("Maintenance"))
                .andExpect(jsonPath("$.items[0].params.bodyEn").value("Details at https://app.moovpark.com/help"));
        mvc.perform(get("/api/admin/notifications").header("X-Forwarded-Host", "center-b.app.moovpark.com").cookie(ownerB))
                .andExpect(jsonPath("$.total").value(0));

        mvc.perform(moovPost(admin.cookie(), "/" + id + "/withdraw", null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
        mvc.perform(moovPost(admin.cookie(), "/" + id + "/withdraw", null)).andExpect(status().isOk());
        assertThat(staffReceived(id)).isEmpty();
        assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE target_id = ? AND center_id IS NULL ORDER BY id", String.class, id.toString()))
                .containsExactly("announcement.send", "announcement.withdraw");
        assertThat(jdbc.queryForList("SELECT payload::text FROM audit_log WHERE target_id = ?", String.class, id.toString()))
                .noneMatch(p -> p.contains("Bảo trì") || p.contains("moovpark.com"));
    }

    @Test
    void ownersOnlyAndSuspendedCenters() throws Exception {
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerB);
        StaffFixtures.Admin admin = staff.newAdmin();
        UUID id = id(mvc.perform(moovPost(admin.cookie(), "", moovRequest("ALL_CENTERS", null, true))).andExpect(status().isCreated()));
        sender.runOnce();
        assertThat(staffReceived(id)).containsExactlyInAnyOrder(ownerAId + "/" + centerA, ownerBId + "/" + centerB);
        assertThat(jdbc.queryForList("SELECT DISTINCT owner_only FROM staff_notifications", Boolean.class)).containsExactly(true);
        // Chủ bị hạ xuống giáo viên không đọc lại được.
        jdbc.update("UPDATE center_members SET role = 'TEACHER' WHERE staff_user_id = ?", ownerAId);
        mvc.perform(get("/api/admin/notifications").header("X-Forwarded-Host", "center-a.app.moovpark.com").cookie(ownerA))
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void moovBatchesFollowACursorOverCentersAndPeople() throws Exception {
        bulkTeachers(centerA, 700);
        bulkTeachers(centerB, 700);
        StaffFixtures.Admin admin = staff.newAdmin();
        UUID id = id(mvc.perform(moovPost(admin.cookie(), "", moovRequest("ALL_CENTERS", null, false))).andExpect(status().isCreated()));
        sender.sendBatch();
        assertThat(state(id)).containsEntry("status", "SENDING").containsEntry("recipients", 1_000);
        sender.runOnce();
        assertThat(state(id)).containsEntry("status", "SENT").containsEntry("recipients", 1_404);
        assertThat(staffReceived(id)).hasSize(1_404).doesNotHaveDuplicates();
    }

    @Test
    void moovTextAndAudienceAreChecked() throws Exception {
        StaffFixtures.Admin admin = staff.newAdmin();
        List<UUID> tooMany = new ArrayList<>();
        for (int i = 0; i < 201; i++) {
            tooMany.add(UUID.randomUUID());
        }
        for (Object[] bad : new Object[][]{{"CENTERS", null}, {"CENTERS", List.of()}, {"CENTERS", List.of(UUID.randomUUID())},
                {"CENTERS", List.of(moovCenter)}, {"CENTERS", List.of(centerA, UUID.randomUUID())}, {"CENTERS", tooMany},
                {"ALL_CENTERS", List.of(centerA)}, {"CENTER_STUDENTS", null}, {null, null}}) {
            @SuppressWarnings("unchecked")
            List<UUID> ids = (List<UUID>) bad[1];
            mvc.perform(moovPost(admin.cookie(), "", moovRequest((String) bad[0], ids, false))).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_AUDIENCE_INVALID"));
            moovAudience(admin, (String) bad[0], ids, false).andExpect(status().isBadRequest());
        }
        for (String field : new String[]{"title", "titleEn"}) {
            Map<String, Object> request = moovRequest("ALL_CENTERS", null, false);
            request.remove(field);
            mvc.perform(moovPost(admin.cookie(), "", request)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_TITLE_INVALID"));
        }
        for (String field : new String[]{"body", "bodyEn"}) {
            Map<String, Object> request = moovRequest("ALL_CENTERS", null, false);
            request.put(field, "ab");
            mvc.perform(moovPost(admin.cookie(), "", request)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_BODY_INVALID"));
        }
        // Thiếu "chỉ chủ" thì không tự hiểu là gửi cả đội.
        Map<String, Object> request = moovRequest("ALL_CENTERS", null, false);
        request.remove("ownersOnly");
        mvc.perform(moovPost(admin.cookie(), "", request)).andExpect(status().isBadRequest());
        assertThat(count("announcements")).isZero();

        setting("announcement.moov_per_day", 1);
        mvc.perform(moovPost(admin.cookie(), "", moovRequest("ALL_CENTERS", null, false))).andExpect(status().isCreated());
        mvc.perform(moovPost(admin.cookie(), "", moovRequest("ALL_CENTERS", null, false))).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_LIMIT"));
        // Hạn mức của Moov không đụng hạn mức trung tâm.
        enroll(student("anna"), centerA, courseA);
        send(ownerA, "a", request("CENTER_STUDENTS", null, "Tiêu đề", "Nội dung")).andExpect(status().isCreated());
    }

    // ── Dựng dữ liệu và gọi ───────────────────────────────────────────────────

    private UUID course(UUID center, UUID createdBy, String title) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO courses (id, center_id, title, created_by) VALUES (?, ?, ?, ?)", id, center, title, createdBy);
        return id;
    }

    private void addToApp(UUID center, UUID course, UUID addedBy) {
        jdbc.update("INSERT INTO center_courses (center_id, course_id, added_by) VALUES (?, ?, ?)", center, course, addedBy);
    }

    private UUID student(String name) {
        return jdbc.queryForObject("INSERT INTO students (phone_enc, phone_idx) VALUES (decode('00', 'hex'), ?) RETURNING id", UUID.class, name);
    }

    private void enroll(UUID student, UUID center, UUID course) {
        enroll(student, center, course, "now() + interval '30 days'");
    }

    private void enroll(UUID student, UUID center, UUID course, String endSql) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '10 days', "
                + endSql + ")", student, center, course);
    }

    private void bulkStudents(int count) {
        jdbc.update("INSERT INTO students (phone_enc, phone_idx) SELECT decode('00', 'hex'), 'bulk-' || g FROM generate_series(1, ?) g", count);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end)"
                + " SELECT id, ?, ?, now() - interval '1 day', now() + interval '30 days' FROM students WHERE phone_idx LIKE 'bulk-%'", centerA, library);
    }

    private void bulkTeachers(UUID center, int count) {
        jdbc.update("WITH added AS (INSERT INTO staff_users (email, full_name) SELECT 'bulk-' || ? || g || '@example.com', 'Bulk'"
                + " FROM generate_series(1, ?) g RETURNING id)"
                + " INSERT INTO center_members (center_id, staff_user_id, role, status) SELECT ?, id, 'TEACHER', 'ACTIVE' FROM added",
                center.toString(), count, center);
    }

    private void setting(String key, int value) {
        jdbc.update("UPDATE platform_settings SET value = ?::jsonb WHERE key = ?", String.valueOf(value), key);
    }

    private static Map<String, Object> request(String audience, UUID courseId, String title, String body) {
        return request(UUID.randomUUID(), audience, courseId, title, body);
    }

    private static Map<String, Object> request(UUID requestId, String audience, UUID courseId, String title, String body) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("requestId", requestId);
        request.put("audience", audience);
        request.put("courseId", courseId);
        request.put("title", title);
        request.put("body", body);
        return request;
    }

    private static Map<String, Object> moovRequest(String audience, List<UUID> centerIds, boolean ownersOnly) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("requestId", UUID.randomUUID());
        request.put("audience", audience);
        request.put("centerIds", centerIds);
        request.put("ownersOnly", ownersOnly);
        request.put("title", "Bảo trì");
        request.put("body", "Tối nay bảo trì");
        request.put("titleEn", "Maintenance");
        request.put("bodyEn", "Details at https://app.moovpark.com/help");
        return request;
    }

    private MockHttpServletRequestBuilder centerPost(Cookie by, String suffix, String path, Object body) throws Exception {
        var request = post(CENTER + path).header("X-Forwarded-Host", "center-" + suffix + ".app.moovpark.com")
                .header("Origin", StaffFixtures.ORIGIN).cookie(by);
        return body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private MockHttpServletRequestBuilder centerPost(Cookie by, String suffix, String path, Map<String, Object> body) throws Exception {
        return centerPost(by, suffix, path, (Object) body);
    }

    private MockHttpServletRequestBuilder moovPost(Cookie by, String path, Object body) throws Exception {
        var request = post(MOOV + path).header("Origin", StaffFixtures.ORIGIN).cookie(by);
        return body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private ResultActions send(Cookie by, String suffix, Map<String, Object> body) throws Exception {
        return mvc.perform(centerPost(by, suffix, "", body));
    }

    private ResultActions audience(Cookie by, String suffix, String audience, UUID courseId) throws Exception {
        return mvc.perform(centerPost(by, suffix, "/audience-count", request(audience, courseId, null, null)));
    }

    private ResultActions moovAudience(StaffFixtures.Admin admin, String audience, List<UUID> ids, boolean ownersOnly) throws Exception {
        return mvc.perform(moovPost(admin.cookie(), "/audience-count", moovRequest(audience, ids, ownersOnly)));
    }

    private ResultActions list(Cookie by, String suffix) throws Exception {
        return mvc.perform(get(CENTER).header("X-Forwarded-Host", "center-" + suffix + ".app.moovpark.com").cookie(by));
    }

    private ResultActions withdraw(Cookie by, String suffix, UUID id) throws Exception {
        return mvc.perform(centerPost(by, suffix, "/" + id + "/withdraw", (Object) null));
    }

    private UUID id(ResultActions result) throws Exception {
        return UUID.fromString(json.readTree(result.andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString())
                .get("id").asText());
    }

    private List<UUID> received(UUID announcement) {
        return jdbc.queryForList("SELECT student_id FROM student_notifications WHERE dedupe_key = ?", UUID.class, "announcement:" + announcement);
    }

    private List<String> staffReceived(UUID announcement) {
        return jdbc.queryForList("SELECT staff_user_id || '/' || center_id FROM staff_notifications WHERE dedupe_key = ?", String.class,
                "announcement:" + announcement);
    }

    private long pushes(UUID announcement) {
        return jdbc.queryForObject("SELECT count(*) FROM push_outbox WHERE params ->> 'announcementId' = ?", Long.class, announcement.toString());
    }

    private Map<String, Object> state(UUID id) {
        return jdbc.queryForMap("SELECT status, recipients, attempts FROM announcements WHERE id = ?", id);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    /** Số phiên đang chờ khoá trong database của test này. */
    private long waiting() {
        return jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'", Long.class);
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("chờ quá lâu").isLessThan(deadline);
            Thread.sleep(20);
        }
    }

    private <T> List<T> parallel(int threads, Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> running = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                running.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : running) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
