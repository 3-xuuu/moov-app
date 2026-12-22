package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.CourseImports;
import com.moovpark.moovapp.content.CourseImports.DraftError;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Bộ kiểm bản nháp nhập khoá (lát I2): bản nháp hợp lệ ra 0 lỗi; mỗi luật có một ca lỗi; một bản nháp hỏng nhiều chỗ ra ĐỦ lỗi trong một lượt, mỗi lỗi đúng {@code path}.
 * Media tham chiếu bằng UUID thật chỉ thấy trong thư viện của CHÍNH trung tâm (cô lập A/B).
 */
@SpringBootTest
class ImportValidatorIT {

    static final String SHA_A = "a".repeat(64);
    static final String SHA_B = "b".repeat(64);
    static final String SHA_C = "c".repeat(64);

    /** Một khoá đủ mọi phần của T1: bài thường, ảnh, dự án, CHECKPOINT bốc theo thẻ, CERT có hai phần (có thực hành), dự án tốt nghiệp, chữ trong ảnh. */
    static final String VALID = """
            {"schemaVersion":1,"draftId":"cb_1:v1","title":"Scratch 3.0","description":"d","teachingLanguage":"vi","subject":"CODING","levels":["8-10"],"world":null,
             "modules":[
              {"title":"Chặng 1","lessons":[
               {"title":"B01","kind":"STANDARD","timeLimitMinutes":null,"plan":null,"examRole":null,"teacherNote":"Lỗi hay gặp: khối thả gần nhưng không dính.",
                "activities":[
                 {"type":"CONTENT","title":"Phần 1","points":0,"section":null,"hintEnabled":false,"meta":{"code":"B01"},
                  "content":{"blocks":[{"type":"TEXT","markdown":"## Hi"},{"type":"IMAGE","mediaId":"frame:img1","alt":"Kịch bản"}]}},
                 {"type":"BLOCK_STAGE","title":"Dự án","points":10,"section":null,"hintEnabled":true,
                  "content":{"prompt":[{"type":"TEXT","markdown":"Làm phim"}],"starterMediaId":"frame:start1",
                   "rubric":{"requiredSprites":[],"requiredOpcodes":["looks_sayforsecs"],"requiredEvents":["event_whenflagclicked"],"minBlocks":10,"minSprites":2},"explanation":null}},
                 {"type":"MCQ","title":"Câu 1","points":10,"section":null,"hintEnabled":true,
                  "content":{"prompt":[{"type":"TEXT","markdown":"Khối nào chạy đầu?"}],"options":[{"id":"a","text":"Cờ xanh","correct":true},{"id":"b","text":"Nhân vật","correct":false}],"multiple":false,"explanation":null}}]},
               {"title":"Thử thách chặng 1","kind":"EXAM","timeLimitMinutes":15,"examRole":"CHECKPOINT",
                "exam":{"sections":[],"rules":{"passScore":70,"maxAttempts":null,"waitHours":0,"minLessonsDone":null,"requiresMock":false,"passMode":"PERCENT","passCount":null,
                  "shuffleQuestions":true,"shuffleOptions":true,"showAnswers":"AFTER_SUBMIT","scoreCounts":"BEST"},"draw":{"rules":[{"tag":"cp1","count":1}],"all":null}},
                "activities":[
                 {"type":"MCQ","title":"C1","points":10,"tag":"cp1","content":{"prompt":[{"type":"TEXT","markdown":"Tọa độ giữa?"}],"options":[{"id":"a","text":"0,0","correct":true},{"id":"b","text":"240,180","correct":false}],"multiple":false,"explanation":null}},
                 {"type":"FILL_BLANK","title":"C2","points":10,"tag":"cp1","content":{"text":"y = {{1}}","blanks":[{"answers":["0"],"caseSensitive":false}],"explanation":null}}]}]},
              {"title":"Chặng 5","lessons":[
               {"title":"Thi thử","kind":"EXAM","timeLimitMinutes":30,"examRole":"MOCK",
                "activities":[{"type":"MCQ","title":"T1","points":10,"content":{"prompt":[{"type":"TEXT","markdown":"Tọa độ giữa?"}],"options":[{"id":"a","text":"0,0","correct":true},{"id":"b","text":"240,180","correct":false}],"multiple":false,"explanation":null}}]},
               {"title":"Thi chứng chỉ","kind":"EXAM","timeLimitMinutes":75,"examRole":"CERT",
                "exam":{"sections":[{"name":"Phần A","minutes":30},{"name":"Phần B","minutes":45}],
                 "rules":{"passScore":70,"maxAttempts":3,"waitHours":24,"minLessonsDone":2,"requiresMock":true,"passMode":"PERCENT","passCount":null,
                  "shuffleQuestions":true,"shuffleOptions":true,"showAnswers":"AFTER_PASS","scoreCounts":"BEST"},
                 "draw":{"rules":[{"tag":"c1","count":1},{"tag":"th","count":1}],"all":null}},
                "activities":[
                 {"type":"MCQ","title":"C1","points":10,"section":"Phần A","tag":"c1","content":{"prompt":[{"type":"TEXT","markdown":"Tọa độ giữa?"}],"options":[{"id":"a","text":"0,0","correct":true},{"id":"b","text":"240,180","correct":false}],"multiple":false,"explanation":null}},
                 {"type":"BLOCK_STAGE","title":"TH1","points":100,"section":"Phần B","tag":"th","content":{"prompt":[{"type":"TEXT","markdown":"Đề TH1"}],"starterMediaId":null,
                  "rubric":{"requiredSprites":[],"requiredOpcodes":["sensing_touchingobject"],"requiredEvents":["event_whenflagclicked"],"minBlocks":12,"minSprites":2},"explanation":null}},
                 {"type":"BLOCK_STAGE","title":"TH2","points":100,"section":"Phần B","tag":"th","content":{"prompt":[{"type":"TEXT","markdown":"Đề TH2"}],"starterMediaId":null,
                  "rubric":{"requiredSprites":[],"requiredOpcodes":["motion_changexby"],"requiredEvents":["event_whenkeypressed"],"minBlocks":10,"minSprites":1},"explanation":null}}]},
               {"title":"Dự án tốt nghiệp","kind":"STANDARD","capstone":true,
                "activities":[{"type":"BLOCK_STAGE","title":"Game của em","points":10,"hintEnabled":true,"content":{"prompt":[{"type":"TEXT","markdown":"Làm game"}],"starterMediaId":null,
                  "rubric":{"requiredSprites":[],"requiredOpcodes":[],"requiredEvents":["event_whenflagclicked"],"minBlocks":30,"minSprites":2},"explanation":null}}]}]}],
             "media":[
              {"id":"img1","kind":"IMAGE","locale":"vi","alt":"Kịch bản","hasText":true,"sha256":"%s","bytes":100,"contentType":"image/png","source":{"type":"blocks_dsl"}},
              {"id":"start1","kind":"PROJECT","locale":null,"alt":null,"hasText":false,"sha256":"%s","bytes":200,"contentType":"application/x.scratch.sb3","source":{"type":"stage_spec"}}],
             "strings":{"vi":{"b01.say":"Xin chào"}}}
            """.formatted(SHA_A, SHA_B);

    static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    ImportValidator validator;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;

    UUID centerA;
    UUID centerB;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(null, jdbc, encoder);
        fixtures.createStaff("import-validator@example.com", "NONE");
        centerA = fixtures.createCenter("validator-a");
        centerB = fixtures.createCenter("validator-b");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void aCompleteValidDraftHasNoErrorsAndIsReadIntoTheTypedDraft() throws Exception {
        CourseImports.Validation v = validator.validate(centerA, JSON.readTree(VALID), true);

        assertThat(v.errors()).isEmpty();
        CourseImports.Draft draft = v.draft();
        assertThat(draft.draftId()).isEqualTo("cb_1:v1");
        assertThat(draft.modules()).hasSize(2);
        assertThat(draft.modules().get(0).lessons().get(0).teacherNote()).startsWith("Lỗi hay gặp");
        assertThat(draft.modules().get(0).lessons().get(0).activities().get(0).meta().path("code").asText()).isEqualTo("B01");
        // Nội dung giữ NGUYÊN BẢN: id media tạm chưa bị thay (lát I4 thay sau khi media đã về).
        assertThat(draft.modules().get(0).lessons().get(0).activities().get(0).activity().content().toString()).contains("frame:img1");
        CourseImports.LessonImport cert = draft.modules().get(1).lessons().get(1);
        assertThat(cert.exam().rules().requiresMock()).isTrue();
        assertThat(cert.exam().rules().minLessonsDone()).isEqualTo(2);
        assertThat(cert.exam().sections()).extracting(CourseImports.ExamSection::name).containsExactly("Phần A", "Phần B");
        assertThat(cert.activities().get(1).tag()).isEqualTo("th");
        assertThat(draft.modules().get(1).lessons().get(2).capstone()).isTrue();
        assertThat(draft.media()).hasSize(2);
        assertThat(draft.strings().get("vi")).containsEntry("b01.say", "Xin chào");
    }

    @Test
    void anOldCourseJobDraftWithoutTheNewFieldsIsStillValid() throws Exception {
        ObjectNode draft = (ObjectNode) JSON.readTree("""
                {"title":"Khoá AI","description":null,"teachingLanguage":"en","subject":"GENERAL","levels":["A1"],"world":null,
                 "modules":[{"title":"M1","lessons":[{"title":"L1","kind":"STANDARD","timeLimitMinutes":null,"plan":null,"examRole":null,
                  "activities":[{"type":"MCQ","title":"Q","points":10,"section":null,"hintEnabled":false,
                   "content":{"prompt":[{"type":"TEXT","markdown":"?"}],"options":[{"id":"a","text":"x","correct":true},{"id":"b","text":"y","correct":false}],"multiple":false,"explanation":null}}]}]}]}
                """);

        assertThat(validator.validate(centerA, draft, false).errors()).isEmpty();
        // Đường nhập đòi khoá idempotency.
        assertThat(codes(validator.validate(centerA, draft, true))).containsExactly("draftId:REQUIRED");
    }

    @Test
    void aBrokenDraftReportsEveryProblemWithItsPathInOnePass() throws Exception {
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        draft.put("surprise", 1);
        draft.put("teachingLanguage", "fr");
        // Bài 1 của B01: ảnh tạm không khai ở media[], MCQ không có đáp án đúng, thẻ bốc ở bài thường, gợi ý ở loại không hỗ trợ, ghi chú meta không phải đối tượng.
        ObjectNode b01 = (ObjectNode) draft.at("/modules/0/lessons/0");
        b01.put("teacherNote", "   ");
        ArrayNode acts = (ArrayNode) b01.get("activities");
        ((ObjectNode) acts.get(0)).set("content", JSON.readTree("{\"blocks\":[{\"type\":\"IMAGE\",\"mediaId\":\"frame:ghost\",\"alt\":\"x\"}]}"));
        ((ObjectNode) acts.get(0)).put("tag", "t1");
        ((ObjectNode) acts.get(0)).put("meta", "text");
        ((ObjectNode) acts.get(2)).set("content", JSON.readTree(
                "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"?\"}],\"options\":[{\"id\":\"a\",\"text\":\"x\",\"correct\":false},{\"id\":\"b\",\"text\":\"y\",\"correct\":false}],\"multiple\":false,\"explanation\":null}"));
        // CHECKPOINT: luật bốc đòi 2 câu từ nhóm chỉ có 2 nhưng thẻ của câu thứ hai đổi đi; điểm đạt ngoài khoảng.
        ObjectNode cp = (ObjectNode) draft.at("/modules/0/lessons/1");
        ((ObjectNode) cp.at("/exam/rules")).put("passScore", 0);
        // CERT: thêm một câu không thuộc phần nào (đề có giờ theo phần).
        ObjectNode cert = (ObjectNode) draft.at("/modules/1/lessons/1");
        ((ArrayNode) cert.get("activities")).add(JSON.readTree("{\"type\":\"MCQ\",\"title\":\"Lạc\",\"points\":10,\"content\":{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"?\"}],\"options\":[{\"id\":\"a\",\"text\":\"x\",\"correct\":true},{\"id\":\"b\",\"text\":\"y\",\"correct\":false}],\"multiple\":false,\"explanation\":null}}"));
        // Dự án tốt nghiệp không có bài dự án.
        ObjectNode capstone = (ObjectNode) draft.at("/modules/1/lessons/2");
        capstone.set("activities", JSON.readTree("[]"));

        List<String> found = codes(validator.validate(centerA, draft, true));

        assertThat(found).contains(
                "surprise:UNKNOWN_FIELD",
                "teachingLanguage:LANGUAGE_UNSUPPORTED",
                "modules[0].lessons[0].teacherNote:TEACHER_NOTE_BLANK",
                "modules[0].lessons[0].activities[0].content.blocks[0].mediaId:FRAME_MEDIA_MISSING",
                "modules[0].lessons[0].activities[0].tag:TAG_NOT_ALLOWED",
                "modules[0].lessons[0].activities[0].meta:WRONG_TYPE",
                "modules[0].lessons[0].activities[2].content:ACTIVITY_INVALID",
                "modules[0].lessons[1].exam:EXAM_CONFIG_INVALID",
                "modules[1].lessons[1]:EXAM_CONFIG_MISMATCH",
                "modules[1].lessons[2].capstone:CAPSTONE_INVALID");
    }

    @Test
    void examRulesFollowTheStudioRules() throws Exception {
        // Bài dự án ngoài đề CERT, gợi ý trong đề, câu có thẻ không có luật bốc đủ câu, bốc ngẫu nhiên cả đề cùng luật theo nhóm.
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        ObjectNode cp = (ObjectNode) draft.at("/modules/0/lessons/1");
        ArrayNode acts = (ArrayNode) cp.get("activities");
        ((ObjectNode) acts.get(0)).put("hintEnabled", true);
        ((ObjectNode) acts.get(1)).put("type", "BLOCK_STAGE");
        ((ObjectNode) cp.at("/exam/draw")).put("all", 1);

        List<String> found = codes(validator.validate(centerA, draft, true));

        assertThat(found).contains(
                "modules[0].lessons[1].activities[0].hintEnabled:ACTIVITY_INVALID",
                "modules[0].lessons[1].activities[1].type:ACTIVITY_INVALID",
                "modules[0].lessons[1].exam:EXAM_CONFIG_INVALID");

        ObjectNode shortDraw = (ObjectNode) JSON.readTree(VALID);
        ((ObjectNode) shortDraw.at("/modules/0/lessons/1/exam/draw/rules/0")).put("count", 5);
        assertThat(codes(validator.validate(centerA, shortDraw, true))).contains("modules[0].lessons[1]:EXAM_CONFIG_MISMATCH");

        ObjectNode projectInCheckpoint = (ObjectNode) JSON.readTree(VALID);
        ((ObjectNode) projectInCheckpoint.at("/modules/1/lessons/1")).put("examRole", "MOCK");
        assertThat(codes(validator.validate(centerA, projectInCheckpoint, true))).contains(
                "modules[1].lessons[1].activities[1].type:ACTIVITY_INVALID", "modules[1].lessons[1].activities[2].type:ACTIVITY_INVALID");
    }

    @Test
    void theSubjectOnlySuggestsActivityTypes() throws Exception {
        // Khoá lập trình mẫu có MATCH và NUMERIC, cả ở bài học lẫn đề thi; soạn tay thêm được nên nhập cũng phải được.
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        JsonNode match = JSON.readTree("""
                {"type":"MATCH","title":"Nối","points":10,"content":{"prompt":[{"type":"TEXT","markdown":"Nối khối với việc"}],
                 "pairs":[{"id":"p1","left":"Cờ xanh","right":"Bắt đầu"},{"id":"p2","left":"Nút đỏ","right":"Dừng"}],"explanation":null}}""");
        JsonNode numeric = JSON.readTree("""
                {"type":"NUMERIC","title":"Số","points":10,"content":{"prompt":[{"type":"TEXT","markdown":"10 cộng 5?"}],"answer":15,"tolerance":0,"unit":null,"explanation":null}}""");
        ((ArrayNode) draft.at("/modules/0/lessons/0/activities")).add(match).add(numeric);
        ArrayNode exam = (ArrayNode) draft.at("/modules/0/lessons/1/activities");
        exam.add(((ObjectNode) match.deepCopy()).put("tag", "cp1")).add(((ObjectNode) numeric.deepCopy()).put("tag", "cp1"));

        CourseImports.Validation coding = validator.validate(centerA, draft, true);

        assertThat(codes(coding)).isEmpty();
        assertThat(coding.draft().subject()).isEqualTo("CODING");
        draft.put("subject", "MATH");
        assertThat(codes(validator.validate(centerA, draft, true))).isEmpty();
        draft.put("subject", "STEAM");
        assertThat(codes(validator.validate(centerA, draft, true))).contains("subject:SUBJECT_INVALID");
    }

    @Test
    void mediaRulesCatchDuplicatesWrongKindsAndConflictingBytes() throws Exception {
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        ArrayNode media = (ArrayNode) draft.get("media");
        // Cùng (id, locale); cùng sha256 với img1 nhưng locale khác; ảnh có chữ không có locale; sha256 sai; loại ảnh lạ.
        media.add(media.get(0).deepCopy());
        ObjectNode other = (ObjectNode) media.get(0).deepCopy();
        other.put("id", "img2").put("locale", "en");
        media.add(other);
        media.add(((ObjectNode) media.get(0).deepCopy()).put("id", "img3").putNull("locale").put("sha256", SHA_C));
        media.add(((ObjectNode) media.get(0).deepCopy()).put("id", "img4").put("sha256", "XYZ"));
        media.add(((ObjectNode) media.get(0).deepCopy()).put("id", "img5").put("sha256", "d".repeat(64)).put("contentType", "image/gif"));
        // Ảnh dùng ở chỗ cần dự án mẫu.
        ((ObjectNode) draft.at("/modules/0/lessons/0/activities/1/content")).put("starterMediaId", "frame:img1");

        List<String> found = codes(validator.validate(centerA, draft, true));

        assertThat(found).contains(
                "media[2].id:MEDIA_DUPLICATE",
                "media[3].sha256:MEDIA_SHA_CONFLICT",
                "media[4].locale:MEDIA_LOCALE_REQUIRED",
                "media[5].sha256:SHA256_INVALID",
                "media[6].contentType:CONTENT_TYPE_INVALID",
                "modules[0].lessons[0].activities[1].content:MEDIA_KIND_MISMATCH");
    }

    @Test
    void mediaGivenByRealUuidMustBeInTheLibraryOfThisCenterOnly() throws Exception {
        UUID image = UUID.randomUUID();
        UUID staff = jdbc.queryForObject("SELECT id FROM staff_users LIMIT 1", UUID.class);
        jdbc.update("""
                INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by)
                VALUES (?, ?, 'IMAGE', 'image/png', 10, 'x.png', ?, ?)""", image, centerB, "k-" + image, staff);
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        ((ObjectNode) draft.at("/modules/0/lessons/0/activities/0/content/blocks/1")).put("mediaId", image.toString());

        // Của trung tâm B: A không thấy (cùng câu trả lời với "không có": không dò được id của trung tâm khác).
        assertThat(codes(validator.validate(centerA, draft, true))).contains("modules[0].lessons[0].activities[0].content:MEDIA_NOT_FOUND");
        assertThat(codes(validator.validate(centerB, draft, true))).doesNotContain("modules[0].lessons[0].activities[0].content:MEDIA_NOT_FOUND");
    }

    @Test
    void countsAndSizesAreLimitedAndTheErrorListIsCapped() throws Exception {
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        ObjectNode b01 = (ObjectNode) draft.at("/modules/0/lessons/0");
        ArrayNode acts = JSON.createArrayNode();
        for (int i = 0; i < 300; i++) {
            acts.add(JSON.readTree("{\"type\":\"NOPE\",\"title\":\"x\",\"content\":{}}"));
        }
        b01.set("activities", acts);

        CourseImports.Validation v = validator.validate(centerA, draft, true);

        assertThat(v.errors()).hasSize(CourseImports.MAX_ERRORS);
        assertThat(v.truncated()).isTrue();
        assertThat(v.draft()).isNull();
        assertThat(codes(v)).contains("modules[0].lessons[0].activities:ACTIVITY_LIMIT");
    }

    @Test
    void anActivityMetaTooLargeIsRejected() throws Exception {
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        ((ObjectNode) draft.at("/modules/0/lessons/0/activities/0")).set("meta", JSON.readTree("{\"big\":\"" + "x".repeat(9000) + "\"}"));
        assertThat(codes(validator.validate(centerA, draft, true))).contains("modules[0].lessons[0].activities[0].meta:META_TOO_LARGE");
    }

    @Test
    void nothingButTheGraduationProjectFollowsTheCertificateExam() throws Exception {
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        ArrayNode lessons = (ArrayNode) draft.at("/modules/1/lessons");
        lessons.insert(0, lessons.remove(1));

        assertThat(codes(validator.validate(centerA, draft, true))).contains("modules[1].lessons[1]:CERT_NOT_LAST");
    }

    @Test
    void anExamCannotRequireWhatTheCourseCannotOffer() throws Exception {
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        ObjectNode rules = (ObjectNode) draft.at("/modules/1/lessons/1/exam/rules");
        rules.put("minLessonsDone", 3);
        ((ObjectNode) draft.at("/modules/1/lessons/0")).put("examRole", "CHECKPOINT");

        assertThat(codes(validator.validate(centerA, draft, true))).contains(
                "modules[1].lessons[1].exam.rules.requiresMock:EXAM_CONFIG_MISMATCH", "modules[1].lessons[1].exam.rules.minLessonsDone:EXAM_CONFIG_MISMATCH");
    }

    @Test
    void sizeLimitsMeasureTheTextPostgresWillStore() throws Exception {
        // 540 cặp gọn là 7 560 byte (dưới 8 192) nhưng jsonb::text thêm hai dấu cách mỗi cặp: 8 640 byte, vượt CHECK của DB.
        StringBuilder meta = new StringBuilder("{");
        for (int i = 0; i < 540; i++) {
            meta.append(i == 0 ? "" : ",").append(String.format("\"k%03d\":\"vvvv\"", i));
        }
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        ((ObjectNode) draft.at("/modules/0/lessons/0/activities/0")).set("meta", JSON.readTree(meta + "}"));

        assertThat(codes(validator.validate(centerA, draft, true))).contains("modules[0].lessons[0].activities[0].meta:META_TOO_LARGE");
    }

    @Test
    void plainTextThatStartsWithFrameIsNotAMediaId() throws Exception {
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        ((ObjectNode) draft.at("/modules/0/lessons/0/activities/2/content/prompt/0")).put("markdown", "frame: một khung hình trong phim là gì?");

        assertThat(validator.validate(centerA, draft, true).errors()).isEmpty();
    }

    @Test
    void anUnknownLessonKindDoesNotAddFalseErrorsToItsActivities() throws Exception {
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        ObjectNode cp = (ObjectNode) draft.at("/modules/0/lessons/1");
        cp.put("kind", "EXAMM");

        List<String> found = codes(validator.validate(centerA, draft, true));

        assertThat(found).contains("modules[0].lessons[1].kind:LESSON_KIND_INVALID");
        assertThat(found).noneMatch(c -> c.startsWith("modules[0].lessons[1].activities"));
    }

    @Test
    void tooManyMediaStillRegistersIdsSoFramesAreNotReportedMissing() throws Exception {
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        ArrayNode media = (ArrayNode) draft.get("media");
        for (int i = 0; i < 2100; i++) {
            media.add(((ObjectNode) media.get(0).deepCopy()).put("id", "extra" + i).put("sha256", String.format("%064x", i + 1)));
        }

        List<String> found = codes(validator.validate(centerA, draft, true));

        assertThat(found).contains("media:MEDIA_LIMIT");
        assertThat(found).noneMatch(c -> c.endsWith("FRAME_MEDIA_MISSING"));
    }

    @Test
    void twoMediaWithTheSameBytesMustAgreeOnTheirDescription() throws Exception {
        ObjectNode draft = (ObjectNode) JSON.readTree(VALID);
        ArrayNode media = (ArrayNode) draft.get("media");
        media.add(((ObjectNode) media.get(0).deepCopy()).put("id", "img2").put("alt", "Mô tả khác"));

        assertThat(codes(validator.validate(centerA, draft, true))).contains("media[2].sha256:MEDIA_SHA_CONFLICT");
    }

    private static List<String> codes(CourseImports.Validation v) {
        return v.errors().stream().map((DraftError e) -> e.path() + ":" + e.code()).toList();
    }
}
