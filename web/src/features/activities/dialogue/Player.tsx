'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site và URL ký đổi mỗi giờ (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useRef, useState } from 'react';
import { Choice } from '../Choice';
import { BlockView } from '../BlockView';
import { ChoiceImage, WithAudio } from '../ChoiceMedia';
import { CorrectAnswer } from '../CorrectAnswer';
import { PauseGlyph, pauseOthers } from '../listening/AudioClip';
import type { PlayerProps } from '../player';
import { boolMap, isRecord, stringMap, type DialogueTurn } from '../types';

/**
 * DIALOGUE (Figma V1-11): hội thoại một đường thẳng. Lời nhân vật hiện bên trái (có nút Nghe nếu có audio), lượt của em bên
 * phải. Lời nhân vật chỉ hiện tới lượt em đang phải chọn: chọn xong thì hiện tiếp. Nộp cả hội thoại một lần (api đòi đủ mọi
 * lượt). Sau khi nộp: lượt đúng xanh, lượt sai đỏ kèm câu đúng. Audio chỉ phát khi bấm (iOS không cho autoplay).
 */
export function DialoguePlayer({ activity, feedback, onChange, initial }: PlayerProps<'DIALOGUE'>) {
  const t = useTranslations('student.learn.dialogue');
  const [choices, setChoices] = useState<Record<string, string>>(() => (initial && 'choices' in initial ? initial.choices : {}));
  const done = feedback !== null;
  const results = boolMap(feedback?.results);
  const correct = stringMap(isRecord(feedback?.correct) ? feedback.correct.choices : null);
  const studentTurns = activity.turns.filter((turn) => turn.speaker === 'STUDENT');
  const pendingIndex = done ? -1 : activity.turns.findIndex((turn) => turn.speaker === 'STUDENT' && !choices[turn.id]);
  const visible = pendingIndex === -1 ? activity.turns : activity.turns.slice(0, pendingIndex + 1);
  const pending = pendingIndex === -1 ? null : activity.turns[pendingIndex];

  const choose = (turnId: string, optionId: string) => {
    const next = { ...choices, [turnId]: optionId };
    setChoices(next);
    onChange(studentTurns.every((turn) => next[turn.id]) ? { choices: next } : null);
  };
  const restart = () => {
    setChoices({});
    onChange(null);
  };

  return (
    <div className="flex flex-col gap-4">
      {activity.prompt ? <BlockView blocks={activity.prompt} /> : null}
      <ol aria-label={t('script', { name: activity.partnerName })} className="flex flex-col gap-4">
        {visible.map((turn) => (
          <li key={turn.id}>
            {turn.speaker === 'PARTNER' ? (
              <PartnerLine name={activity.partnerName} turn={turn} />
            ) : (
              <StudentLine
                turn={turn}
                chosen={choices[turn.id] ?? null}
                verdict={done ? (results[turn.id] ? 'right' : 'wrong') : null}
                correctText={done && !results[turn.id] ? (turn.options.find((option) => option.id === correct[turn.id])?.text ?? null) : null}
              />
            )}
          </li>
        ))}
      </ol>
      {pending && pending.speaker === 'STUDENT' ? (
        <div
          role="radiogroup"
          aria-label={t('options')}
          // Các ô chia đều chiều ngang (Figma V1-11): tối đa 3 cột, ít ô hơn thì mỗi ô rộng hơn.
          className={`grid gap-2 ${optionColumns(pending.options.length)}`}
        >
          {pending.options.map((option, index) => (
            <WithAudio key={option.id} url={option.audioUrl}>
              <Choice badge={String.fromCharCode(65 + index)} onClick={() => choose(pending.id, option.id)}>
                <ChoiceImage url={option.imageUrl} />
                {option.text}
              </Choice>
            </WithAudio>
          ))}
        </div>
      ) : null}
      {!done && Object.keys(choices).length > 0 ? (
        <button type="button" onClick={restart} className="self-start text-[15px] font-semibold text-accent-ink underline underline-offset-4 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy">
          {t('restart')}
        </button>
      ) : null}
    </div>
  );
}

function PartnerLine({ name, turn }: { name: string; turn: Extract<DialogueTurn, { speaker: 'PARTNER' }> }) {
  const t = useTranslations('student.learn.dialogue');
  const tAudio = useTranslations('student.audio');
  const audio = useRef<HTMLAudioElement>(null);
  const [playing, setPlaying] = useState(false);
  return (
    <div className="flex items-end gap-3">
      <img src="/site/avatar-1.webp" alt="" width={48} height={48} className="size-12 shrink-0 rounded-full border-2 border-white shadow-[0_3px_0_var(--site-lift)]" />
      <div className="min-w-0">
        <p className="mb-1 font-display text-[13px] font-semibold text-muted">{name}</p>
        <div className="flex items-center gap-3 rounded-2xl rounded-bl-md bg-accent-soft px-4 py-3">
          {turn.audioUrl ? (
            <>
              <audio ref={audio} src={turn.audioUrl} preload="metadata" onPlay={() => setPlaying(true)} onPause={() => setPlaying(false)} onError={() => audio.current?.pause()} />
              <button
                type="button"
                aria-label={playing ? tAudio('pause') : t('listen')}
                onClick={() => {
                  const node = audio.current;
                  if (!node) return;
                  if (playing) {
                    node.pause();
                    return;
                  }
                  pauseOthers(node);
                  if (node.error) node.load();
                  node.currentTime = 0;
                  void node.play().catch(() => undefined);
                }}
                className="grid size-11 shrink-0 touch-manipulation place-items-center rounded-xl bg-site-cyan text-site-night focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy"
              >
                {playing ? <PauseGlyph size={20} /> : <SpeakerIcon />}
              </button>
            </>
          ) : null}
          <p className="font-display text-[length:var(--content-text)] font-semibold">{turn.text}</p>
        </div>
      </div>
    </div>
  );
}

function StudentLine({
  turn,
  chosen,
  verdict,
  correctText,
}: {
  turn: Extract<DialogueTurn, { speaker: 'STUDENT' }>;
  chosen: string | null;
  verdict: 'right' | 'wrong' | null;
  correctText: string | null;
}) {
  const t = useTranslations('student.learn.dialogue');
  const text = turn.options.find((option) => option.id === chosen)?.text;
  const tone = verdict === 'right' ? 'bg-pill-positive-bg text-pill-positive-ink border-positive' : verdict === 'wrong' ? 'bg-pill-negative-bg text-pill-negative-ink border-negative' : 'bg-site-orange-soft border-transparent';
  return (
    <div className="flex items-end justify-end gap-3">
      <div className="flex max-w-[85%] min-w-0 flex-col items-end gap-1">
        <p className="font-display text-[13px] font-semibold text-muted">{t('you')}</p>
        {text ? (
          <p className={`rounded-2xl rounded-br-md border-2 px-4 py-3 font-display text-[length:var(--content-text)] font-semibold ${tone}`}>
            {text}
            {verdict ? <span className="sr-only"> ({verdict === 'right' ? t('right') : t('wrong')})</span> : null}
          </p>
        ) : (
          <p className="rounded-2xl border-2 border-dashed border-control px-4 py-3 font-display text-[length:var(--content-text)] text-muted">{t('choose')}</p>
        )}
        {correctText ? <CorrectAnswer compact label={t('correctLabel')}>{correctText}</CorrectAnswer> : null}
      </div>
      <img src="/site/avatar-2.webp" alt="" width={48} height={48} className="size-12 shrink-0 rounded-full border-2 border-white shadow-[0_3px_0_var(--site-lift)]" />
    </div>
  );
}

function SpeakerIcon() {
  return (
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d="M11 4.702a.705.705 0 0 0-1.203-.498L6.413 7.587A1.4 1.4 0 0 1 5.416 8H3a1 1 0 0 0-1 1v6a1 1 0 0 0 1 1h2.416a1.4 1.4 0 0 1 .997.413l3.383 3.384A.705.705 0 0 0 11 19.298z" />
      <path d="M16 9a5 5 0 0 1 0 6M19.364 18.364a9 9 0 0 0 0-12.728" />
    </svg>
  );
}

/** Ô chia đều chiều ngang (Figma V1-11), không để một ô mồ côi ở hàng dưới: 2 và 4 ô chia hai cột, từ 3 ô (trừ 4) chia ba. */
function optionColumns(count: number): string {
  if (count === 2 || count === 4) return 'sm:grid-cols-2';
  return count >= 3 ? 'sm:grid-cols-3' : '';
}
