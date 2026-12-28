package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.content.PracticeSet;
import com.moovpark.moovapp.content.TalkTasks;
import com.moovpark.moovapp.content.WritingGuide;
import com.moovpark.moovapp.content.WritingRubrics;
import com.moovpark.moovapp.content.internal.activity.ActivityType;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Mẫu đề luyện (Nhóm 15): số câu, dạng đề, giờ từng phần, thang điểm. Câu dẫn là chữ tự viết, không chép đề của Cambridge, IELTS, ETS; phần câu hỏi để {@link #PLACEHOLDER} cho giáo viên soạn.
 * Đề Nói là bài học thường (không giờ, không thang điểm): câu nói tự do là {@code TALK}, câu đọc to là {@code SPEAKING}.
 */
final class PracticeTemplates {

    /** Chữ đứng chỗ đề chưa soạn. Còn chữ này thì không xuất bản được ({@link PracticeGaps}). */
    static final String PLACEHOLDER = "[Chưa soạn: viết đề ở đây]";

    /**
     * @param type {@code WRITING}, {@code TALK} hay {@code SPEAKING} (đọc to). Câu đọc to không có giờ; {@code taskType} của nó chỉ để web ghi nhãn, nội dung bài không lưu
     * @param weight hệ số khi tính điểm phần. @param suggestedMinutes giờ gợi ý cho riêng câu, null là không gợi ý
     * @param prepSeconds, talkSeconds giờ chuẩn bị và giờ nói, chỉ câu {@code TALK}
     * @param lead câu dẫn chung bằng tiếng Anh, đứng trước phần giáo viên soạn
     */
    record Question(ActivityType type, String title, String rubric, String taskType, int weight, Integer suggestedMinutes, Integer prepSeconds, Integer talkSeconds, String lead) {

        /** Số chữ tối thiểu ({@link WritingRubrics}, cùng số giáo viên thấy lúc chấm); null là dạng đề không đòi. */
        Integer minWords() {
            return type == ActivityType.WRITING ? WritingRubrics.minWords(rubric, taskType) : null;
        }

        /** Đề cần giáo viên tải hình và mô tả hình. */
        boolean picture() {
            return Boolean.TRUE.equals(switch (type) {
                case WRITING -> WritingGuide.picture(rubric, taskType);
                case TALK -> TalkTasks.picture(rubric, taskType);
                default -> false;
            });
        }
    }

    /** @param minutes null với bài học thường (không tính giờ) */
    record Section(String name, Integer minutes, List<Question> questions) {
    }

    record Template(String key, PracticeSet practiceSet, String lessonKind, String scoreScale, List<Section> sections) {

        boolean exam() {
            return "EXAM".equals(lessonKind);
        }

        /** Null với bài học thường. */
        Integer totalMinutes() {
            return exam() ? sections.stream().mapToInt(Section::minutes).sum() : null;
        }
    }

    private static final List<Template> WRITING = List.of(
            cambridge("MOVERS_WRITING", "MOVERS", concat(
                    numbered(1, 2, "CAMBRIDGE_A1_MOVERS", "MOVERS_COMPLETE_SENTENCE", "Look at the picture. Finish the sentence."),
                    numbered(3, 2, "CAMBRIDGE_A1_MOVERS", "MOVERS_ANSWER_QUESTION", "Look at the picture. Answer the question."),
                    numbered(5, 2, "CAMBRIDGE_A1_MOVERS", "MOVERS_WRITE_SENTENCE", "Look at the picture. Write one sentence about it."))),
            cambridge("FLYERS_WRITING", "FLYERS", List.of(
                    question("Story", "CAMBRIDGE_A2_FLYERS", "PICTURE_STORY", "Look at the pictures and write the story. Write 20 words or more."))),
            cambridge("KET_WRITING", "KET", List.of(
                    question("Email", "CAMBRIDGE_A2_KEY", "EMAIL", "Read the message below and write your reply. Write 25 words or more."),
                    question("Story", "CAMBRIDGE_A2_KEY", "PICTURE_STORY", "Look at the pictures and write the story they show. Write 35 words or more."))),
            cambridge("PET_WRITING", "PET", List.of(
                    question("Email", "CAMBRIDGE_B1_PRELIMINARY", "EMAIL", "Read the email below and write your answer. Write 100 words or more."),
                    question("Article", "CAMBRIDGE_B1_PRELIMINARY", "ARTICLE", "Read the notice below and write your article. Write 100 words or more."))),
            ielts("IELTS_WRITING_ACADEMIC", "ACADEMIC", "Describe the main features of the figure below and compare them where it helps. Write at least 150 words."),
            ielts("IELTS_WRITING_GENERAL", "GENERAL", "Write a letter for the situation below. Write at least 150 words."),
            new Template("TOEIC_WRITING", new PracticeSet(PracticeSet.WRITING, "TOEIC", null), "EXAM", "TOEIC_RAW", List.of(
                    new Section("Questions 1-5", 8, numbered(1, 5, "TOEIC_SW", "TOEIC_W_PICTURE_SENTENCE", "Write one sentence about the picture. Use the two words or phrases given.")),
                    new Section("Questions 6-7", 20, numbered(6, 2, "TOEIC_SW", "TOEIC_W_WRITTEN_REQUEST", "Read the email below and write a reply.")),
                    new Section("Question 8", 30, List.of(question("Question 8", "TOEIC_SW", "TOEIC_W_OPINION_ESSAY",
                            "Give your opinion on the question below and support it with reasons and examples. Write at least 300 words."))))));

    private static final String STARTERS = "CAMBRIDGE_PRE_A1_STARTERS";
    private static final String MOVERS = "CAMBRIDGE_A1_MOVERS";
    private static final String FLYERS = "CAMBRIDGE_A2_FLYERS";
    private static final String KET = "CAMBRIDGE_A2_KEY";
    private static final String PET = "CAMBRIDGE_B1_PRELIMINARY";
    private static final String IELTS = "IELTS_ACADEMIC";
    private static final String TOEIC = "TOEIC_SW";

    private static final List<Template> SPEAKING = List.of(
            // Đề thật: chỉ và đặt thẻ vào tranh, trả lời về tranh, về thẻ, về bản thân. Ở đây không có giám khảo nên hai phần đầu thành nói tên những gì em thấy.
            speaking("STARTERS_SPEAKING", "STARTERS",
                    part("Part 1", talk("Question 1", STARTERS, "DESCRIBE_PICTURE", 10, 45, "Look at the picture. Say what you can see.")),
                    part("Part 2", talk("Question 2", STARTERS, "DESCRIBE_PICTURE", 10, 30, "Look at the small pictures. Say the name of each thing.")),
                    part("Part 3", numbered("Question ", 3, 4, title -> talk(title, STARTERS, "ANSWER_QUESTION", 0, 20, "Read the question and say your answer.")))),
            speaking("MOVERS_SPEAKING", "MOVERS",
                    part("Part 1", talk("Question 1", MOVERS, "DESCRIBE_PICTURE", 10, 60, "Look at the two pictures. They are not the same. Say what is different.")),
                    part("Part 2", talk("Question 2", MOVERS, "TELL_STORY", 15, 60, "Look at the pictures. Tell the story, starting with the first one.")),
                    part("Part 3", numbered("Question ", 3, 4, title -> talk(title, MOVERS, "ANSWER_QUESTION", 0, 20, "Read the question and say your answer.")))),
            speaking("FLYERS_SPEAKING", "FLYERS",
                    part("Part 1", talk("Question 1", FLYERS, "DESCRIBE_PICTURE", 10, 60, "Look at the two pictures and find what is different. Talk about each difference.")),
                    part("Part 2", talk("Question 2", FLYERS, "TELL_STORY", 15, 90, "These pictures make a story. Look at them, then tell it from the beginning to the end.")),
                    part("Part 3", numbered("Question ", 3, 4, title -> talk(title, FLYERS, "ANSWER_QUESTION", 0, 20, "Answer the question. Say as much as you can.")))),
            speaking("KET_SPEAKING", "KET",
                    part("Part 1", numbered("Question ", 1, 4, title -> talk(title, KET, "ANSWER_QUESTION", 0, 20, "Answer the question about you in full sentences."))),
                    part("Part 2", concat(
                            List.of(talk("Question 5", KET, "DESCRIBE_PICTURE", 10, 60, "Look at the picture. Say what you can see and what the people are doing.")),
                            numbered("Question ", 6, 2, title -> talk(title, KET, "DISCUSSION", 0, 45, "Say what you think about the question below and explain why."))))),
            speaking("PET_SPEAKING", "PET",
                    part("Part 1", numbered("Question ", 1, 4, title -> talk(title, PET, "ANSWER_QUESTION", 0, 30, "Answer the question and add a reason or an example."))),
                    part("Part 2", talk("Question 5", PET, "DESCRIBE_PICTURE", 10, 60, "Describe the photo. Talk about the place, the people and what is happening.")),
                    part("Part 3", talk("Question 6", PET, "DISCUSSION", 20, 90, "Read the situation below. Talk about each choice, then say which one is best and why.")),
                    part("Part 4", numbered("Question ", 7, 2, title -> talk(title, PET, "DISCUSSION", 0, 45, "Give your opinion on the question below and explain your reasons.")))),
            speaking("IELTS_SPEAKING", "IELTS",
                    part("Part 1", numbered("Part 1, Question ", 1, 4, title -> talk(title, IELTS, "IELTS_PART_1", 0, 30, "Answer the question about your own life and experience."))),
                    part("Part 2", talk("Part 2", IELTS, TalkTasks.IELTS_PART_2, 60, 120,
                            "Talk about the topic on the card. You have one minute to prepare and up to two minutes to speak. Use the points to help you.")),
                    part("Part 3", numbered("Part 3, Question ", 1, 4, title -> talk(title, IELTS, "IELTS_PART_3", 0, 60, "Discuss the question below. Give your view and support it with reasons and examples.")))),
            speaking("TOEIC_SPEAKING", "TOEIC",
                    // Đề thật là một đoạn khoảng 45 giây: giáo viên dán cả đoạn vào một câu đọc to (ReadingText: tới 150 từ, ghi 60 giây).
                    part("Questions 1-2", numbered("Question ", 1, 2, title -> readAloud(title, "TOEIC_S_READ_ALOUD", "Read the text aloud. Speak clearly and at a natural speed."))),
                    part("Questions 3-4", numbered("Question ", 3, 2, title -> talk(title, TOEIC, "TOEIC_S_DESCRIBE_PICTURE", 45, 30, "Describe the picture in as much detail as you can."))),
                    part("Questions 5-7", respond(5, "TOEIC_S_RESPOND", 3, "Answer the question below. Use the whole speaking time.")),
                    part("Questions 8-10", respond(8, TalkTasks.TOEIC_RESPOND_WITH_INFO, 45, "Use the information below to answer the question.")),
                    part("Question 11", talk("Question 11", TOEIC, "TOEIC_S_OPINION", 45, 60, "State your opinion on the question below and support it with reasons or examples."))));

    static final List<Template> ALL = Stream.concat(WRITING.stream(), SPEAKING.stream()).toList();

    private PracticeTemplates() {
    }

    static Optional<Template> find(String key) {
        return ALL.stream().filter(template -> template.key().equals(key)).findFirst();
    }

    private static Question question(String title, String rubric, String taskType, String lead) {
        return writing(title, rubric, taskType, 1, null, lead);
    }

    private static Question writing(String title, String rubric, String taskType, int weight, Integer suggestedMinutes, String lead) {
        return new Question(ActivityType.WRITING, title, rubric, taskType, weight, suggestedMinutes, null, null, lead);
    }

    private static Question talk(String title, String rubric, String taskType, int prepSeconds, int talkSeconds, String lead) {
        return new Question(ActivityType.TALK, title, rubric, taskType, 1, null, prepSeconds, talkSeconds, lead);
    }

    private static Question readAloud(String title, String taskType, String lead) {
        return new Question(ActivityType.SPEAKING, title, TOEIC, taskType, 1, null, null, null, lead);
    }

    /** Ba câu TOEIC liền nhau: nói 15, 15, 30 giây, chuẩn bị 3 giây (riêng câu đầu {@code firstPrep}, ví dụ để đọc thông tin). */
    private static List<Question> respond(int from, String taskType, int firstPrep, String lead) {
        return List.of(talk("Question " + from, TOEIC, taskType, firstPrep, 15, lead),
                talk("Question " + (from + 1), TOEIC, taskType, 3, 15, lead),
                talk("Question " + (from + 2), TOEIC, taskType, 3, 30, lead));
    }

    /** {@code count} câu cùng dạng, đặt tên {@code prefix + n} từ {@code from}. */
    private static List<Question> numbered(String prefix, int from, int count, Function<String, Question> question) {
        return IntStream.range(from, from + count).mapToObj(n -> question.apply(prefix + n)).toList();
    }

    /** Câu Viết cùng dạng, đặt tên "Question n". */
    private static List<Question> numbered(int from, int count, String rubric, String taskType, String lead) {
        return numbered("Question ", from, count, title -> question(title, rubric, taskType, lead));
    }

    @SafeVarargs
    private static List<Question> concat(List<Question>... lists) {
        return Stream.of(lists).flatMap(List::stream).toList();
    }

    private static Section part(String name, Question question) {
        return new Section(name, null, List.of(question));
    }

    private static Section part(String name, List<Question> questions) {
        return new Section(name, null, questions);
    }

    /** Đề Nói là bài học thường; phần chỉ để hộp chọn mẫu xếp nhóm. */
    private static Template speaking(String key, String system, Section... sections) {
        return new Template(key, new PracticeSet(PracticeSet.SPEAKING, system, null), "STANDARD", "NONE", List.of(sections));
    }

    /** Đề Viết Cambridge là bài học thường: không tính giờ, không thang điểm. */
    private static Template cambridge(String key, String system, List<Question> questions) {
        return new Template(key, new PracticeSet(PracticeSet.WRITING, system, null), "STANDARD", "NONE", List.of(new Section("Writing", null, questions)));
    }

    /** MỘT phần 60 phút chứa cả hai Task để em quay lại sửa Task 1 được (hết giờ một phần là khoá phần đó). Task 2 đứng sau: {@code ExamScoring} tính hệ số 2. */
    private static Template ielts(String key, String variant, String task1) {
        String rubric = "IELTS_" + variant;
        return new Template(key, new PracticeSet(PracticeSet.WRITING, PracticeSet.IELTS, variant), "EXAM", "IELTS_BAND", List.of(new Section("Writing", 60, List.of(
                writing("Task 1", rubric, "IELTS_TASK_1", 1, 20, task1),
                writing("Task 2", rubric, "IELTS_TASK_2", 2, 40, "Give your opinion on the topic below and support it with reasons and examples. Write at least 250 words.")))));
    }
}
