package com.moovpark.moovapp.learning.internal;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Đề thi làm từng phần (B25): mỗi phần có đồng hồ riêng, các phần nối tiếp nhau như đề thật. Hàm thuần: phần hiện tại suy ra từ giờ bắt đầu, giờ của từng phần, những phần học sinh
 * đã bấm "sang phần kế" sớm và giờ hiện tại, nên không cần job nền và hai instance api luôn cho cùng câu trả lời.
 *
 * <p>Phần {@code i} bắt đầu khi phần {@code i-1} kết thúc; phần kết thúc lúc hết giờ của nó, hoặc sớm hơn nếu học sinh bấm sang phần kế. Không bấm thì thời gian còn lại của phần đó
 * mất (như đề thật: hết giờ Listening là sang Reading, không chờ ai). Hết giờ phần cuối là hết đề.</p>
 */
final class ExamSections {

    /** @param status {@code DONE}, {@code CURRENT} hoặc {@code UPCOMING}; {@code startsAt} và {@code endsAt} của phần chưa tới là dự kiến nếu học sinh không bấm sang sớm */
    record Slot(String name, int minutes, Instant startsAt, Instant endsAt, String status) {
    }

    /** @param current chỉ số phần hiện tại (phần cuối khi {@code finished}); @param finished đã hết giờ phần cuối */
    record Plan(int current, boolean finished, List<Slot> slots) {

        String currentName() {
            return slots.get(current).name();
        }
    }

    private ExamSections() {
    }

    /**
     * @param closed giờ học sinh bấm sang phần kế, theo chỉ số của phần được đóng; giờ sau hạn của phần đó bị coi như không bấm
     */
    static Plan plan(List<String> names, List<Integer> minutes, Instant startedAt, Map<Integer, Instant> closed, Instant now) {
        List<Slot> slots = new ArrayList<>();
        int current = -1;
        Instant cursor = startedAt;
        for (int i = 0; i < names.size(); i++) {
            Instant nominalEnd = cursor.plus(Duration.ofMinutes(minutes.get(i)));
            Instant early = closed.get(i);
            Instant end = early != null && early.isBefore(nominalEnd) && early.isAfter(cursor) ? early : nominalEnd;
            String status;
            if (current >= 0) {
                status = "UPCOMING";
            } else if (now.isBefore(end) || i == names.size() - 1 && !now.isAfter(end)) {
                status = "CURRENT";
                current = i;
            } else {
                status = "DONE";
            }
            slots.add(new Slot(names.get(i), minutes.get(i), cursor, end, status));
            cursor = end;
        }
        boolean finished = current < 0;
        if (finished) {
            current = names.size() - 1;
            Slot last = slots.get(current);
            slots.set(current, new Slot(last.name(), last.minutes(), last.startsAt(), last.endsAt(), "DONE"));
        }
        return new Plan(current, finished, List.copyOf(slots));
    }
}
