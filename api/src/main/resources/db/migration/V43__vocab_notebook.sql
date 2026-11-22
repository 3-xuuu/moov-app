-- V43: sổ tay từ vựng (plan GĐ2 mục 4, lát B14, Figma V2-05). Module learning.

-- Mỗi từ em đã gặp ở bài thẻ (FLASHCARD) là một dòng, theo (học sinh, trung tâm, khoá, từ đã chuẩn hoá). Cùng từ ở nhiều bài của một khoá
-- gộp một dòng; sang khoá khác là dòng khác (từ có nghĩa riêng theo khoá). term_key là khoá chuẩn hoá (ActivityCodec.termKey: NFKC, bỏ
-- khoảng trắng thừa, hạ chữ thường): app gửi lại đúng chuỗi này khi ôn.
-- term_key tối đa 300 ký tự (ActivityCodec.MAX_TERM_KEY: soạn bài từ chối từ dài hơn sau chuẩn hoá).
-- term, meaning, phonetic, example, media: chụp từ thẻ ở lần nộp gần nhất (giáo viên sửa thẻ thì lần học sau cập nhật).
-- seen_count: số lần em gặp từ này (mỗi lần nộp bài thẻ và mỗi lần ôn); wrong_count: số lần bấm "Ôn lại"; streak: số lần nhớ đúng liên tiếp
-- tính tới giờ (về 0 khi bấm "Ôn lại"); mastered_at: lúc streak đạt setting vocab.mastery_streak (null nếu chưa, hoặc đã quên: bấm "Ôn lại"
-- thì mất trạng thái đã thuộc).
-- "Hay sai" = wrong_count > 0 và chưa thuộc; "đã thuộc" = mastered_at không null.
-- last_quest_day: ngày (múi giờ trung tâm) từ này đã được tính vào nhiệm vụ "ôn từ hay sai": mỗi từ chỉ tính một lần mỗi ngày, nếu không em
-- bấm ôn lặp một từ để cày phần thưởng.
-- Không có khoá ngoại tới courses và media_assets (giáo viên gỡ khoá hay media là chuyện thường, như activity_progress): sổ giữ chữ, hình
-- hay tiếng không còn thì app không hiện.
CREATE TABLE vocab_entries (
    student_id      uuid         NOT NULL,
    center_id       uuid         NOT NULL,
    course_id       uuid         NOT NULL,
    term_key        text         NOT NULL,
    term            text         NOT NULL,
    meaning         text         NOT NULL,
    phonetic        text,
    example         text,
    image_media_id  uuid,
    audio_media_id  uuid,
    seen_count      integer      DEFAULT 1 NOT NULL,
    wrong_count     integer      DEFAULT 0 NOT NULL,
    streak          integer      DEFAULT 0 NOT NULL,
    mastered_at     timestamptz,
    last_quest_day  date,
    created_at      timestamptz  DEFAULT now() NOT NULL,
    updated_at      timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_vocab_entries PRIMARY KEY (student_id, center_id, course_id, term_key),
    CONSTRAINT fk_vocab_entries_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_vocab_entries_center FOREIGN KEY (center_id) REFERENCES centers(id),
    CONSTRAINT ck_vocab_entries_counts CHECK (seen_count >= 1 AND wrong_count >= 0 AND streak >= 0),
    CONSTRAINT ck_vocab_entries_key CHECK (length(term_key) BETWEEN 1 AND 300)
);

-- Số nhớ đúng liên tiếp để thành "đã thuộc".
INSERT INTO platform_settings (key, value) VALUES ('vocab.mastery_streak', '3');

-- Nhiệm vụ "ôn từ hay sai" (B12) có nguồn tiến độ từ giờ (Vocab.review).
UPDATE daily_quests SET enabled = true WHERE kind = 'REVIEW_WRONG_WORDS';
