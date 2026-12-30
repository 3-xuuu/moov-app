package com.moovpark.moovapp.learning;

import java.util.UUID;

/** Một lần thi vừa nộp (em nộp hay hết giờ), phát trong transaction nộp bài: người nghe dùng {@code AFTER_COMMIT}. */
public record ExamSubmitted(UUID centerId, UUID attemptId) {
}
