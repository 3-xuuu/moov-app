-- V47: cổng AI, chống lạm dụng, AI cho học sinh (plan GĐ2 mục 4, lát B18, Figma V2-07, V2-08, V3-09, V4-04). Module mới ai; learning (điểm luyện nói);
-- content (gợi ý Auto-Hint, loại bài SPEAKING).

-- ─── Nhật ký mọi lượt dùng AI của học sinh ─────────────────────────────────────────────────
-- Một dòng cho MỖI lượt, kể cả lượt bị chặn (V4-04 có dòng "Bị chặn", credit 0). Nhật ký AI của phụ huynh đọc bảng này qua API công khai của ai.
--   feature       HINT (gợi ý Auto-Hint), PRONUNCIATION (chấm phát âm); B19 thêm GENERATE, TRANSLATE cho Studio
--   summary       tóm tắt "con hỏi gì" cho phụ huynh: tên bài tập (gợi ý), câu cần đọc (phát âm); KHÔNG có giọng nói, câu trả lời hay đáp án của em
--   status        PENDING (đã trừ credit, đang gọi AI), DONE, FAILED (AI lỗi: đã hoàn credit), BLOCKED (bị chặn trước khi trừ, credit 0)
--   block_reason  với BLOCKED: AI_OFF (công tắc toàn hệ thống), PARENT_OFF (phụ huynh không cho dùng), IP_BLOCKED, COOLDOWN, DAILY_CAP, NO_CREDIT
--   credits       số AI credit đã trừ cho lượt này (0 nếu bị chặn); refunded: đã hoàn lại (status FAILED)
--   result        kết quả đã trả cho em (gợi ý, điểm phát âm): để gửi lại cùng request_id thì trả đúng kết quả cũ, không gọi AI và không trừ credit lần hai.
--                 Không có audio (audio của trẻ không lưu, plan GĐ2 mục 8, điểm 6)
-- request_id do app sinh mỗi lần bấm: UNIQUE theo (học sinh, trung tâm), cũng là gốc của khoá sổ ai-use:<request_id> và ai-refund:<request_id>.
CREATE TABLE ai_requests (
    id            uuid         DEFAULT gen_random_uuid() NOT NULL,
    request_id    uuid         NOT NULL,
    student_id    uuid         NOT NULL,
    center_id     uuid         NOT NULL,
    feature       varchar(16)  NOT NULL,
    summary       varchar(200),
    status        varchar(12)  NOT NULL,
    block_reason  varchar(16),
    credits       integer      DEFAULT 0 NOT NULL,
    refunded      boolean      DEFAULT false NOT NULL,
    error_code    varchar(40),
    result        jsonb,
    activity_id   uuid,
    created_at    timestamptz  DEFAULT now() NOT NULL,
    finished_at   timestamptz,
    CONSTRAINT pk_ai_requests PRIMARY KEY (id),
    CONSTRAINT fk_ai_requests_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_ai_requests_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ux_ai_requests_request UNIQUE (student_id, center_id, request_id),
    CONSTRAINT ck_ai_requests_feature CHECK (feature IN ('HINT', 'PRONUNCIATION')),
    CONSTRAINT ck_ai_requests_status CHECK (status IN ('PENDING', 'DONE', 'FAILED', 'BLOCKED')),
    CONSTRAINT ck_ai_requests_block CHECK ((status = 'BLOCKED') = (block_reason IS NOT NULL)),
    CONSTRAINT ck_ai_requests_block_reason CHECK (block_reason IS NULL OR block_reason IN ('AI_OFF', 'PARENT_OFF', 'IP_BLOCKED', 'COOLDOWN', 'DAILY_CAP', 'NO_CREDIT')),
    CONSTRAINT ck_ai_requests_credits CHECK (credits >= 0 AND (status <> 'BLOCKED' OR credits = 0)),
    CONSTRAINT ck_ai_requests_refund CHECK (NOT refunded OR (status = 'FAILED' AND credits > 0))
);

-- Nhật ký của một em (phụ huynh xem), mới nhất trước. Và các lượt PENDING bị bỏ dở (job dọn).
CREATE INDEX ix_ai_requests_student ON ai_requests (student_id, center_id, created_at DESC, id DESC);
CREATE INDEX ix_ai_requests_pending ON ai_requests (created_at) WHERE status = 'PENDING';
-- Gợi ý trước đó của một bài tập (previousHints gửi AI) và job dọn theo thời gian.
CREATE INDEX ix_ai_requests_activity ON ai_requests (student_id, center_id, activity_id, created_at) WHERE activity_id IS NOT NULL;
CREATE INDEX ix_ai_requests_created ON ai_requests (created_at);

-- ─── IP bị khoá ────────────────────────────────────────────────────────────────────────────
-- IP vượt ai.ip_max_per_minute lượt AI trong một phút thì tự khoá ai.ip_block_minutes phút (lạm dụng, một máy dựng nhiều tài khoản). Lưu BĂM của IP
-- (RateLimiter.key): địa chỉ IP là dữ liệu cá nhân, không nằm ở DB dạng đọc được (AGENTS.md, mục Giới hạn tần suất).
CREATE TABLE ai_ip_blocks (
    ip_hash       varchar(64) NOT NULL,
    blocked_until timestamptz NOT NULL,
    created_at    timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_ai_ip_blocks PRIMARY KEY (ip_hash)
);

CREATE INDEX ix_ai_ip_blocks_until ON ai_ip_blocks (blocked_until);

-- ─── Gợi ý Auto-Hint ───────────────────────────────────────────────────────────────────────
-- Giáo viên bật cho từng bài tập (Figma V6-03). Chỉ có nghĩa với loại bài có đáp án máy chấm được (MCQ, FILL_BLANK, MATCH, ORDER, NUMERIC) và ngoài
-- đề thi: ActivityService kiểm tra (CHECK không đọc được bảng khác). Vào snapshot từ schema 6.
ALTER TABLE activities ADD COLUMN hint_enabled boolean DEFAULT false NOT NULL;

-- ─── Loại bài SPEAKING ─────────────────────────────────────────────────────────────────────
-- Danh sách câu em phải đọc; mỗi câu chấm qua AI (điểm lưu ở speaking_scores), nộp bài đọc điểm đã lưu.
ALTER TABLE activities DROP CONSTRAINT ck_activities_type;
ALTER TABLE activities ADD CONSTRAINT ck_activities_type
    CHECK (type IN ('CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE', 'WRITING', 'SPEAKING'));

-- ─── Điểm luyện nói ────────────────────────────────────────────────────────────────────────
-- Điểm AI chấm cho từng câu (0 đến 100) của một em. context là NIL UUID cho bài học thường, hoặc id lần thi (exam_attempts.id) cho bài Nói trong đề thi:
-- chấm từng câu NGAY LÚC THI (có thể gọi AI), còn lúc nộp chỉ ĐỌC điểm đã lưu, nên chấm đề không gọi mạng. Lưu điểm TỐT NHẤT của câu và số lần chấm.
-- last_quest_day: ngày (giờ trung tâm) câu này đã được tính vào nhiệm vụ "luyện nói" (mỗi câu một lần mỗi ngày, để em không cày bằng một câu).
-- Không có khoá ngoại tới activities (giáo viên xoá bài là chuyện thường, như activity_progress).
CREATE TABLE speaking_scores (
    student_id      uuid        NOT NULL,
    center_id       uuid        NOT NULL,
    activity_id     uuid        NOT NULL,
    item_id         varchar(12) NOT NULL,
    context         uuid        DEFAULT '00000000-0000-0000-0000-000000000000' NOT NULL,
    score           smallint    NOT NULL,
    attempts        integer     DEFAULT 1 NOT NULL,
    last_quest_day  date,
    updated_at      timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_speaking_scores PRIMARY KEY (student_id, center_id, activity_id, item_id, context),
    CONSTRAINT fk_speaking_scores_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_speaking_scores_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_speaking_scores_score CHECK (score BETWEEN 0 AND 100),
    CONSTRAINT ck_speaking_scores_attempts CHECK (attempts >= 1)
);

-- Nhiệm vụ "luyện nói" (B12) có nguồn tiến độ từ giờ (SpeakingScores.record); bảng nhiệm vụ chỉ HIỆN nó khi em được dùng AI (Quests.board).
UPDATE daily_quests SET enabled = true WHERE kind = 'SPEAKING';

-- ─── Setting ───────────────────────────────────────────────────────────────────────────────
-- Công tắc toàn hệ thống: TẮT cho tới khi có engine AI thật (prod giữ tắt, cấu hình moovapp.ai.mode cũng để off). Bước 1 của mỗi lượt.
INSERT INTO platform_settings (key, value) VALUES ('ai.enabled', 'false');
-- Chờ chừng này giây giữa hai lượt AI của một em (bước 4), và tối đa chừng này lượt mỗi ngày (bước 5, ngày theo giờ Việt Nam).
INSERT INTO platform_settings (key, value) VALUES ('ai.cooldown_seconds', '5');
INSERT INTO platform_settings (key, value) VALUES ('ai.daily_cap', '50');
-- Lượt bị chặn (bước 1 đến 5) ghi nhật ký tối đa chừng này dòng mỗi giờ cho một em: máy dò cứ gọi liên tục khi AI tắt không làm phình bảng.
INSERT INTO platform_settings (key, value) VALUES ('ai.blocked_log_per_hour', '30');
-- Giá mỗi lượt (AI credit).
INSERT INTO platform_settings (key, value) VALUES ('ai.cost_hint', '1');
INSERT INTO platform_settings (key, value) VALUES ('ai.cost_pronunciation', '2');
-- Số bước gợi ý tối đa cho một bài tập (gợi ý càng về sau càng lộ nhiều).
INSERT INTO platform_settings (key, value) VALUES ('ai.hint_max_steps', '3');
-- Tự khoá IP: quá chừng này lượt AI trong một phút thì khoá chừng này phút (bước 3). Đủ rộng cho cả một lớp cùng ngồi sau một IP nhà trường.
INSERT INTO platform_settings (key, value) VALUES ('ai.ip_max_per_minute', '120');
INSERT INTO platform_settings (key, value) VALUES ('ai.ip_block_minutes', '30');
-- Giới hạn file giọng nói của một lượt chấm phát âm: dung lượng (byte) và độ dài (giây). Hợp đồng cổng AI: 1MB, 15 giây, cũng là trần của setting (chỉ hạ xuống được).
INSERT INTO platform_settings (key, value) VALUES ('ai.audio_max_bytes', '1048576');
INSERT INTO platform_settings (key, value) VALUES ('ai.audio_max_seconds', '15');
-- Giữ nhật ký AI bao nhiêu ngày; lượt PENDING bị bỏ dở quá chừng này phút thì job dọn đánh dấu FAILED và hoàn credit.
INSERT INTO platform_settings (key, value) VALUES ('ai.log_keep_days', '180');
INSERT INTO platform_settings (key, value) VALUES ('ai.pending_timeout_minutes', '10');
