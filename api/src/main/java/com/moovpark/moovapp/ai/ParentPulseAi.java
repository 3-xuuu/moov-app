package com.moovpark.moovapp.ai;

import java.util.List;
import java.util.UUID;

/**
 * API công khai của module {@code ai} cho Parent Pulse (pilot có cờ tắt): tóm tắt tiến độ của con bằng ngôn ngữ phụ huynh. Chỉ gửi số liệu học tập đã
 * lọc và chữ do giáo viên đặt (đã qua kiểm liên hệ); KHÔNG gửi tên thật, email hay mã học sinh. AI trả lời "con" để phụ huynh tự thấy tên trong app/thư.
 */
public interface ParentPulseAi {

    /** @param title tên bài học (đã lọc liên hệ ở người gọi); @param scorePercent điểm phần trăm hoặc null nếu bài không có điểm */
    record Lesson(String title, boolean passed, Integer scorePercent, int attempts, int hints) {
    }

    /** @param name tên phần thi (đã lọc liên hệ); @param pointsEarned điểm phần; @param pointsPossible điểm tối đa phần */
    record ExamSection(String name, Integer pointsEarned, Integer pointsPossible) {
    }

    /**
     * @param language ngôn ngữ của phụ huynh ({@code vi} hoặc {@code en}); @param milestone {@code STAGE}, {@code CHECKPOINT}, {@code MOCK} hoặc {@code CERT};
     *                 @param courseTitle tên khoá (đã lọc liên hệ); @param stageTitle tên chặng nếu có; @param lessons các bài trong chặng; @param examSections
     *                 điểm theo phần của bài thi nếu có; @param buddyQuestions số câu em đã hỏi Buddy trong kỳ
     */
    record Request(String language, String milestone, String courseTitle, String stageTitle, List<Lesson> lessons, List<ExamSection> examSections, int buddyQuestions) {
    }

    /** @param summary đoạn tóm tắt ngắn; @param strengths 2–3 điểm con làm tốt; @param nextSteps 1–2 việc nên làm tiếp */
    record Result(String summary, List<String> strengths, List<String> nextSteps) {
    }

    /** Tóm tắt tiến độ; ném RuntimeException nếu AI lỗi/chưa cấu hình (người gọi tự bỏ phần tóm tắt và vẫn gửi thư). */
    Result summarize(UUID requestId, Request request);

    /** Cổng AI có bật và sẵn sàng không. */
    boolean available();
}
