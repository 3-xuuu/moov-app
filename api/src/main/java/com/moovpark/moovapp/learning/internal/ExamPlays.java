package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Lượt nghe của bài nghe trong một lần thi ({@code exam_attempts.listening_plays}). Một lượt tính khi em NGHE HẾT; mỗi bài giữ thêm MỘT lượt đang mở: quá {@link #UNFINISHED_AFTER} mà chưa báo
 * nghe hết (tải lại trang giữa chừng) thì tính là đã nghe. Mở lượt khác khi lượt trước còn mới thì GIỮ giờ bắt đầu cũ, nên tải lại liên tục cũng không nghe thêm được.
 */
@Component
class ExamPlays {

    /** Máy chủ không biết thời lượng file (thư viện media không lưu), nên dùng một mốc chung. */
    static final Duration UNFINISHED_AFTER = Duration.ofSeconds(60);

    /** @param done mã các lượt đã tính; @param open mã lượt đang mở; @param since giờ DB lượt mở đầu tiên chưa được nghe hết */
    record Log(List<String> done, String open, Instant since) {
    }

    private record Row(Map<String, Log> logs, Instant now) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    ExamPlays(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Ghi một lượt bắt đầu ({@code started}) hay nghe hết. Gọi lại cùng mã không đếm thêm.
     *
     * @return số lượt đã dùng của bài (không quá {@code max})
     */
    @Transactional
    int record(UUID attemptId, UUID activityId, UUID playId, boolean started, int max) {
        Row row = lock(attemptId);
        Log log = age(row.logs().getOrDefault(activityId.toString(), new Log(List.of(), null, null)), row.now(), max);
        List<String> done = new ArrayList<>(log.done());
        String play = playId.toString();
        Log next = log;
        if (!done.contains(play)) {
            if (started) {
                if (done.size() < max) {
                    next = new Log(done, play, log.open() == null ? row.now() : log.since());
                }
            } else {
                if (done.size() < max) {
                    done.add(play);
                }
                next = new Log(done, null, null);
            }
        }
        row.logs().put(activityId.toString(), next);
        save(attemptId, row.logs());
        return next.done().size();
    }

    /**
     * Số lượt đã dùng của từng bài trong {@code limits} (bài không giới hạn bỏ qua), tính luôn lượt mở đã quá mốc. Gọi mỗi lần phát trạng thái bài thi, tức cả lúc tải lại trang.
     */
    @Transactional
    Map<UUID, Integer> used(UUID attemptId, Map<UUID, Integer> limits) {
        Map<UUID, Integer> used = new LinkedHashMap<>();
        if (limits.values().stream().noneMatch(max -> max > 0)) {
            return used;
        }
        Row row = lock(attemptId);
        boolean changed = false;
        for (Map.Entry<UUID, Integer> limit : limits.entrySet()) {
            if (limit.getValue() <= 0) {
                continue;
            }
            Log log = row.logs().get(limit.getKey().toString());
            if (log != null) {
                Log aged = age(log, row.now(), limit.getValue());
                changed |= !aged.equals(log);
                row.logs().put(limit.getKey().toString(), aged);
                log = aged;
            }
            used.put(limit.getKey(), log == null ? 0 : log.done().size());
        }
        if (changed) {
            save(attemptId, row.logs());
        }
        return used;
    }

    private static Log age(Log log, Instant now, int max) {
        if (log.open() == null || log.since() == null || log.since().plus(UNFINISHED_AFTER).isAfter(now)) {
            return log;
        }
        List<String> done = new ArrayList<>(log.done());
        if (done.size() < max) {
            done.add(log.open());
        }
        return new Log(done, null, null);
    }

    private Row lock(UUID attemptId) {
        return jdbc.sql("SELECT listening_plays::text AS plays, clock_timestamp() AS now FROM exam_attempts WHERE id = :id FOR NO KEY UPDATE")
                .param("id", attemptId)
                .query((rs, i) -> new Row(read(rs.getString("plays")), rs.getObject("now", OffsetDateTime.class).toInstant())).single();
    }

    private Map<String, Log> read(String text) {
        try {
            return new HashMap<>(json.readValue(text, new TypeReference<Map<String, Log>>() {
            }));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Lượt nghe đã lưu không đọc được", e);
        }
    }

    private void save(UUID attemptId, Map<String, Log> logs) {
        try {
            jdbc.sql("UPDATE exam_attempts SET listening_plays = CAST(:plays AS jsonb) WHERE id = :id").param("plays", json.writeValueAsString(logs)).param("id", attemptId).update();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
