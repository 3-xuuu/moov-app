package com.moovpark.moovapp.arena.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.StudentDevices;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

/**
 * Đấu trường của học sinh (B22). Học sinh từ phiên đăng nhập, trung tâm từ host: không có id học sinh hay trung tâm nào trong URL hay body. Vào hàng chờ, trả lời và mở luồng SSE đi
 * qua {@link StudentDevices#requireActive} như nộp bài ("máy đang học"); sảnh, bảng và trạng thái hàng chờ chỉ cần đăng nhập.
 */
@RestController
@RequestMapping("/api/student/arena")
class ArenaController {

    /** @param topic khoá chủ đề ({@code quick-math}); @param mode DUEL (1v1) hoặc GROUP (nhóm 4) */
    record QueueRequest(@NotBlank @Size(max = 30) String topic, @NotBlank @Size(max = 10) String mode) {
    }

    /** @param questionNo số thứ tự câu (1 trở đi) em đang trả lời; @param optionId lựa chọn 0 đến 3 (chỉ số trong danh sách lựa chọn của câu đó) */
    record AnswerRequest(@Min(1) @Max(100) int questionNo, @Min(0) @Max(AnswerCode.MAX_ANSWER) int optionId) {
    }

    /** @param topic khoá chủ đề ({@code quick-math}) */
    record ChallengeRequest(@NotBlank @Size(max = 30) String topic) {
    }

    /** @param code mã 6 ký tự bạn gửi (không phân biệt hoa thường, khoảng trắng hai đầu bị bỏ) */
    record JoinChallengeRequest(@NotBlank @Size(max = 12) String code) {
    }

    private final CurrentStudent student;
    private final StudentDevices devices;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final ArenaService service;
    private final ArenaChallenges challenges;

    ArenaController(CurrentStudent student, StudentDevices devices, CurrentTenant tenant, CenterLookup centers, ArenaService service, ArenaChallenges challenges) {
        this.student = student;
        this.devices = devices;
        this.tenant = tenant;
        this.centers = centers;
        this.service = service;
        this.challenges = challenges;
    }

    /** Sảnh: mùa, điểm hạng và bậc, chủ đề, trạng thái hàng chờ, trận gần đây. */
    @GetMapping
    ArenaService.ArenaLobbyView lobby() {
        return service.lobby(student.requireId(), centerId());
    }

    /** Bảng của trung tâm theo {@code scope}: {@code week} (mặc định), {@code month} hay {@code season}. */
    @GetMapping("/board")
    ArenaService.ArenaBoardView board(@RequestParam(defaultValue = "week") String scope) {
        return service.board(student.requireId(), centerId(), scope);
    }

    /** Trạng thái hàng chờ (IDLE, WAITING, MATCHED kèm id trận): máy khách hỏi mỗi giây trong lúc chờ ghép. */
    @GetMapping("/queue")
    ArenaService.ArenaQueueView queue() {
        return service.queue(student.requireId(), centerId());
    }

    @PostMapping("/queue")
    ArenaService.ArenaQueueView join(HttpServletRequest request, @Valid @RequestBody QueueRequest body) {
        UUID studentId = devices.requireActive(request);
        return service.join(studentId, centerId(), body.topic(), body.mode());
    }

    @DeleteMapping("/queue")
    ArenaService.ArenaQueueView leave() {
        return service.leave(student.requireId(), centerId());
    }

    /** Ảnh chụp trạng thái trận một lần (cùng dữ liệu với luồng SSE): để lấy lại trạng thái khi SSE bị chặn. */
    @GetMapping("/matches/{id}")
    LiveMatch.ArenaSnapshot match(HttpServletRequest request, @PathVariable UUID id) {
        return service.snapshot(devices.requireActive(request), id);
    }

    /**
     * Luồng SSE của trận: mỗi lần trạng thái đổi là một sự kiện {@code state} mang ảnh chụp đầy đủ riêng của em (kết nối lại nhận ngay ảnh chụp mới nhất). Trả
     * lời bằng {@code POST .../answers}, không qua luồng này.
     */
    @GetMapping(path = "/matches/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter events(HttpServletRequest request, HttpServletResponse response, @PathVariable UUID id) {
        UUID studentId = devices.requireActive(request);
        // Không để proxy hay trình duyệt giữ đệm hay lưu luồng (Caddy cũng tắt nén và đệm ở đường dẫn này).
        // no-transform: proxy trung gian (kể cả proxy của `next dev`) không nén hay đệm luồng, nếu không sự kiện chỉ tới khi luồng đóng.
        response.setHeader("Cache-Control", "no-store, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        return service.subscribe(studentId, id);
    }

    /** Trả lời một câu. Hạn tính theo đồng hồ của server; trả lời trễ hay hai lần bị từ chối (xem {@link LiveMatch#answer}). */
    @PostMapping("/matches/{id}/answers")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void answer(HttpServletRequest request, @PathVariable UUID id, @Valid @RequestBody AnswerRequest body) {
        service.answer(devices.requireActive(request), id, body.questionNo(), body.optionId());
    }

    /** Tạo thách đấu bằng mã (B23): trả thách đấu mới (có mã để gửi bạn). Trận từ thách đấu là giao hữu: không đổi điểm hạng, không thưởng năng lượng. */
    @PostMapping("/challenges")
    ArenaChallenges.ArenaChallengeState createChallenge(HttpServletRequest request, @Valid @RequestBody ChallengeRequest body) {
        return challenges.create(devices.requireActive(request), centerId(), body.topic());
    }

    /** Vào thách đấu của bạn bằng mã (bạn ở bất kỳ trung tâm nào). */
    @PostMapping("/challenges/join")
    ArenaChallenges.ArenaChallengeState joinChallenge(HttpServletRequest request, @Valid @RequestBody JoinChallengeRequest body) {
        return challenges.join(devices.requireActive(request), centerId(), body.code());
    }

    /** Thách đấu hiện tại của em ({@code challenge} null nếu không có): máy khách hỏi mỗi giây trong lúc chờ bạn và chờ sẵn sàng, rồi mở trận khi có {@code matchId}. */
    @GetMapping("/challenges/current")
    ArenaChallenges.ArenaChallengeState currentChallenge() {
        return challenges.current(student.requireId(), centerId());
    }

    /** Bấm sẵn sàng. Cả hai sẵn sàng thì trận bắt đầu. */
    @PostMapping("/challenges/current/ready")
    ArenaChallenges.ArenaChallengeState readyChallenge(HttpServletRequest request) {
        return challenges.ready(devices.requireActive(request), centerId());
    }

    /** Rời thách đấu: người tạo thì huỷ, bạn thì nhường chỗ. */
    @DeleteMapping("/challenges/current")
    ArenaChallenges.ArenaChallengeState leaveChallenge() {
        return challenges.leave(student.requireId(), centerId());
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }
}
