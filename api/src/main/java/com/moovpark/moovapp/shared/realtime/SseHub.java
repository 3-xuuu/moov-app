package com.moovpark.moovapp.shared.realtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Hub Server-Sent Events của một instance api (B22). Dùng {@link SseEmitter} của Spring MVC: không WebSocket, không message broker.
 *
 * <p>Gửi theo TRẠNG THÁI, không theo sự kiện: mỗi lần đổi, người gọi đưa ẢNH CHỤP trạng thái đầy đủ của riêng người nhận. Mỗi kết nối chỉ giữ ảnh chụp MỚI NHẤT
 * chưa gửi: kết nối chậm bỏ qua các ảnh trung gian thay vì dồn hàng đợi, và kết nối lại thì {@link #open} gửi ngay ảnh chụp hiện tại. Ảnh chụp mang số thứ tự
 * (do người gọi đặt) để máy khách bỏ ảnh cũ đến muộn.</p>
 *
 * <p>Việc ghi ra mạng chạy trên luồng ảo riêng, KHÔNG ở luồng của người gọi: một máy khách đọc chậm không làm đứng đồng hồ của trận. Mỗi kết nối chỉ có một lượt
 * ghi tại một thời điểm. Nhịp giữ kết nối 15 giây (dòng chú thích SSE) để proxy không cắt kết nối rảnh.</p>
 *
 * <p>Trạng thái nằm trong RAM của MỘT instance: chỉ chạy một instance api khi dùng hub này (AGENTS.md).</p>
 */
@Component
public class SseHub implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(SseHub.class);

    /** Nhịp giữ kết nối (giây). */
    static final long HEARTBEAT_SECONDS = 15;

    /** Lý do kết thúc gửi cho máy khách trong sự kiện {@code end}. */
    public static final String END_DONE = "done";
    public static final String END_REPLACED = "replaced";

    private static final class Connection {
        final String channel;
        final UUID subscriber;
        final SseEmitter emitter;
        /** Ảnh chụp mới nhất chưa gửi; ghi đè ảnh cũ chưa kịp gửi. */
        final AtomicReference<Object> pending = new AtomicReference<>();
        final AtomicBoolean draining = new AtomicBoolean();
        /** Kênh đã đóng: sau khi gửi nốt ảnh chụp chờ thì gửi sự kiện kết thúc rồi hoàn tất kết nối. */
        volatile boolean closing;
        /** Lý do gửi trong sự kiện {@code end}: {@code done} (kênh đóng) hay {@code replaced} (người dùng mở kết nối mới ở nơi khác). */
        volatile String endReason = END_DONE;
        final AtomicBoolean completed = new AtomicBoolean();

        Connection(String channel, UUID subscriber, SseEmitter emitter) {
            this.channel = channel;
            this.subscriber = subscriber;
            this.emitter = emitter;
        }
    }

    private final ConcurrentHashMap<String, ConcurrentHashMap<UUID, Connection>> channels = new ConcurrentHashMap<>();
    private final ExecutorService writers = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("sse-writer-", 0).factory());

    /**
     * Mở một kết nối. Kết nối cũ của cùng người trong cùng kênh (mở tab thứ hai, tải lại trang) bị đóng: mỗi người một kết nối mỗi kênh.
     *
     * @param first ảnh chụp gửi ngay sau khi mở (trạng thái hiện tại), để kết nối lại không phải đợi lần đổi kế tiếp
     */
    public SseEmitter open(String channel, UUID subscriber, Object first, Duration timeout) {
        SseEmitter emitter = new SseEmitter(timeout.toMillis());
        Connection connection = new Connection(channel, subscriber, emitter);
        // get-or-create và put là MỘT bước nguyên tử theo kênh: `remove` cũng đi qua `compute` nên không thể gỡ bản đồ kênh ngay giữa hai bước và để kết nối mới nằm trong
        // một bản đồ đã bị tách (kết nối đó sẽ không bao giờ nhận được ảnh chụp).
        Connection[] replacedHolder = new Connection[1];
        channels.compute(channel, (key, existing) -> {
            ConcurrentHashMap<UUID, Connection> subscribers = existing != null ? existing : new ConcurrentHashMap<>();
            replacedHolder[0] = subscribers.put(subscriber, connection);
            return subscribers;
        });
        Connection replaced = replacedHolder[0];
        emitter.onCompletion(() -> remove(connection));
        emitter.onTimeout(emitter::complete);
        emitter.onError(error -> remove(connection));
        if (replaced != null) {
            // Báo cho kết nối cũ biết nó bị thay (sự kiện `end`) rồi mới đóng: EventSource coi đóng từ server là đứt mạng và tự nối lại, hai tab sẽ đá nhau mãi.
            replaced.endReason = END_REPLACED;
            replaced.closing = true;
            schedule(replaced);
        }
        push(connection, first);
        return emitter;
    }

    /** Gửi ảnh chụp mới cho một người trong kênh. Người đó không còn kết nối thì bỏ qua (không lỗi). */
    public void publish(String channel, UUID subscriber, Object state) {
        ConcurrentHashMap<UUID, Connection> subscribers = channels.get(channel);
        Connection connection = subscribers == null ? null : subscribers.get(subscriber);
        if (connection != null) {
            push(connection, state);
        }
    }

    /** Đóng mọi kết nối của kênh (trận đã xong và đã gửi ảnh chụp cuối). Ảnh chụp đang chờ gửi vẫn được gửi trước, rồi sự kiện {@code end} (máy khách đóng EventSource, không nối lại). */
    public void close(String channel) {
        ConcurrentHashMap<UUID, Connection> subscribers = channels.remove(channel);
        if (subscribers == null) {
            return;
        }
        for (Connection connection : subscribers.values()) {
            connection.closing = true;
            schedule(connection);
        }
    }

    /** Số kết nối đang mở (cho kiểm tra và đo). */
    public int connections() {
        int total = 0;
        for (ConcurrentHashMap<UUID, Connection> subscribers : channels.values()) {
            total += subscribers.size();
        }
        return total;
    }

    /** Nhịp giữ kết nối: một dòng chú thích SSE (máy khách bỏ qua) để proxy không cắt kết nối rảnh. */
    @Scheduled(fixedDelay = HEARTBEAT_SECONDS * 1000, initialDelay = HEARTBEAT_SECONDS * 1000)
    void heartbeat() {
        for (ConcurrentHashMap<UUID, Connection> subscribers : channels.values()) {
            for (Connection connection : subscribers.values()) {
                writers.execute(() -> {
                    try {
                        connection.emitter.send(SseEmitter.event().comment("keepalive"));
                    } catch (IOException | IllegalStateException e) {
                        remove(connection);
                    }
                });
            }
        }
    }

    @Override
    public void destroy() {
        writers.shutdownNow();
    }

    private void push(Connection connection, Object state) {
        connection.pending.set(state);
        schedule(connection);
    }

    private void schedule(Connection connection) {
        if (connection.draining.compareAndSet(false, true)) {
            writers.execute(() -> drain(connection));
        }
    }

    /** Chạy khi đã giữ {@code draining}: ghi ảnh chụp mới nhất cho tới khi hết. Chỉ một lượt ghi chạy trên một kết nối. */
    private void drain(Connection connection) {
        try {
            Object state;
            while ((state = connection.pending.getAndSet(null)) != null) {
                connection.emitter.send(SseEmitter.event().name("state").data(state, MediaType.APPLICATION_JSON));
            }
        } catch (IOException | IllegalStateException e) {
            // Máy khách đã đóng hoặc kết nối đã hoàn tất: bỏ kết nối, không phải lỗi của trận.
            remove(connection);
        } catch (RuntimeException e) {
            log.warn("Không ghi được ảnh chụp SSE của kênh {}", connection.channel, e);
            remove(connection);
        } finally {
            connection.draining.set(false);
            if (connection.pending.get() != null) {
                // Có ảnh chụp mới đến giữa lúc vòng ghi kết thúc và lúc nhả cờ: ghi tiếp.
                schedule(connection);
            } else if (connection.closing && connection.completed.compareAndSet(false, true)) {
                try {
                    connection.emitter.send(SseEmitter.event().name("end").data(connection.endReason));
                } catch (IOException | IllegalStateException e) {
                    // Máy khách đã đi rồi: chỉ còn việc hoàn tất.
                }
                connection.emitter.complete();
            }
        }
    }

    private void remove(Connection connection) {
        channels.computeIfPresent(connection.channel, (key, subscribers) -> {
            // Chỉ gỡ đúng kết nối này: kết nối mới của cùng người (thay thế) phải còn. Kênh rỗng thì bỏ luôn (trả null).
            subscribers.remove(connection.subscriber, connection);
            return subscribers.isEmpty() ? null : subscribers;
        });
    }
}
