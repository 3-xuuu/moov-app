package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Lời gọi AI của job nền, chờ được lúc ai-service khởi động lại (mỗi lần bên đó lên bản mới, khoảng một phút): gọi lại CHÍNH yêu cầu đó thay vì ghi bài hỏng. Chỉ chờ khi
 * {@link AiGatewayException#unavailable()}; mọi lỗi ai-service tự trả về đi thẳng ra ngoài. Không dùng cho lượt của học sinh: em đang đợi.
 */
@Component
class RestartWait {

    /** Số lần gọi lại một yêu cầu: với 15 giây mỗi lần là một phút. */
    static final int MAX_WAITS = 4;
    /** Ngần này yêu cầu liền đã chờ hết mức mà vẫn không gọi được: thôi chờ, không giữ worker duy nhất thêm nữa. */
    static final int MAX_STREAK = 3;

    private final StudioJobStore store;
    private final Duration delay;

    /** @param delay test rút ngắn thời gian chờ */
    RestartWait(StudioJobStore store, @Value("${moovapp.ai.restart-delay:15s}") Duration delay) {
        this.store = store;
        this.delay = delay;
    }

    /** @param result tiến độ của job, ghi lại (và gia hạn khoá) trước mỗi lần gọi lại */
    Run start(StudioJobStore.Claimed job, ObjectNode result) {
        return new Run(job, result);
    }

    /** Một lượt chạy của một job. */
    final class Run {

        private final StudioJobStore.Claimed job;
        private final ObjectNode result;
        private int streak;

        private Run(StudioJobStore.Claimed job, ObjectNode result) {
            this.job = job;
            this.result = result;
        }

        /** ai-service vắng mặt lâu hơn một lần khởi động lại: từ đây {@link #call} chỉ gọi một lần, không chờ. */
        boolean over() {
            return streak >= MAX_STREAK;
        }

        /**
         * @throws AiGatewayException       lỗi của lần gọi cuối; vẫn {@code unavailable()} nếu đã chờ hết mức
         * @throws StudioJobStore.LostClaim giáo viên dừng job trong lúc chờ
         */
        <T> T call(Supplier<T> request) {
            for (int waits = 0; ; waits++) {
                try {
                    T value = request.get();
                    streak = 0;
                    return value;
                } catch (AiGatewayException e) {
                    if (!e.unavailable()) {
                        streak = 0;
                        throw e;
                    }
                    if (over() || waits == MAX_WAITS) {
                        streak++;
                        throw e;
                    }
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException interrupted) {
                        // moov-app đang tắt: dừng cả lượt, phần còn lại để lượt sau của job.
                        Thread.currentThread().interrupt();
                        streak = MAX_STREAK;
                        throw e;
                    }
                }
                store.save(job, result);
            }
        }
    }
}
