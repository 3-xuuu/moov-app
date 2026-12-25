'use client';

import { GemCost } from '@/features/student/ui/ai/GemCost';
import { useTranslations } from 'next-intl';
import { useRef, useState } from 'react';
import { isApiError } from '@/shared/api/http';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useAiPronunciation, useAiStatus, type AiPronunciation } from '@/features/student/ui/ai/ai';
import { NoCredit } from '@/features/student/ui/ai/HintPanel';
import { MicIcon, StopIcon, Volume2Icon } from '@/features/student/ui/hub/icons';
import { BTN_NAVY, BTN_ORANGE, CARD, FOCUS } from '@/features/student/ui/hub/styles';
import { BlockView } from '../BlockView';
import type { PlayerProps } from '../player';
import { recordLimitMs, useRecorder } from './recorder';
import { bandOf, isMissed, wordBand, type Band } from './score';

/** Phiên âm IPA luôn nằm giữa hai dấu gạch chéo, dù engine AI đã kèm sẵn hay chưa. */
const slashed = (ipa: string | undefined) => (ipa ?? '').replace(/^\/?/, '/').replace(/\/?$/, '/');

type Sentence = { id: string; text: string; audioUrl: string | null };

const BAND_TEXT: Record<Band, string> = { good: 'text-pill-positive-ink', fair: 'text-site-orange-ink', poor: 'text-pill-negative-ink underline decoration-4 underline-offset-8' };
const BAND_INK: Record<Band, string> = { good: 'text-pill-positive-ink', fair: 'text-site-orange-ink', poor: 'text-pill-negative-ink' };
const BAND_CHIP: Record<Band, string> = { good: 'border-positive bg-pill-positive-bg text-pill-positive-ink', fair: 'border-site-orange bg-site-orange-soft text-site-orange-ink', poor: 'border-negative bg-pill-negative-bg text-pill-negative-ink' };

/**
 * SPEAKING (V2-07, V1-16, V1-17): danh sách câu em đọc thành tiếng. Mỗi lần đọc là một lượt chấm của Moov AI (trừ AI Credit); api giữ điểm tốt
 * nhất của từng câu và nộp bài đọc điểm đã lưu (nộp `{}`), nên player không bao giờ gửi điểm. Hiện từng từ theo điểm (xanh, vàng, đỏ có gạch chân:
 * không chỉ màu) và mẹo đọc cho từ yếu. AI tắt, phụ huynh không cho dùng hay hết credit thì em vẫn nghe mẫu và đọc luyện, chỉ không có điểm.
 * Không có `speaking` (xem trước ở Studio) thì chỉ nghe mẫu.
 */
export function SpeakingPlayer({ activity, feedback, onChange, speaking }: PlayerProps<'SPEAKING'>) {
  const t = useTranslations('student.learn.speaking');
  const status = useAiStatus();
  const [scores, setScores] = useState<Record<string, AiPronunciation>>({});
  const [active, setActive] = useState<string | null>(null);
  const live = !!speaking && !!status.data?.pronunciationEnabled && !!status.data.parentAllowed;
  const cost = status.data?.pronunciationCost ?? 0;
  const maxSeconds = status.data?.audioMaxSeconds ?? 0;
  const noCredit = live && (status.data?.balance ?? 0) < cost;
  return (
    <div className="flex flex-col gap-4">
      <BlockView blocks={activity.prompt} />
      {!speaking ? null : !live && status.data ? <p className="rounded-xl bg-site-paper-2 p-3 text-[15px] text-site-text-2">{t('off')}</p> : null}
      {live && cost > 0 ? <p className="text-sm text-site-muted">{t('cost', { cost })}</p> : null}
      {noCredit ? <NoCredit /> : null}
      <ol className="flex flex-col gap-4">
        {activity.sentences.map((sentence, index) => (
          <SentenceCard
            key={sentence.id}
            number={index + 1}
            sentence={sentence}
            result={scores[sentence.id] ?? null}
            canRecord={live && !noCredit && !feedback && maxSeconds > 0}
            limitMs={recordLimitMs(maxSeconds)}
            busy={active !== null && active !== sentence.id}
            onActive={setActive}
            speaking={speaking}
            cost={cost}
            onScored={(result) => {
              setScores((old) => ({ ...old, [sentence.id]: result }));
              onChange({});
            }}
          />
        ))}
      </ol>
    </div>
  );
}

function SentenceCard({
  number,
  sentence,
  result,
  canRecord,
  limitMs,
  busy,
  onActive,
  speaking,
  cost,
  onScored,
}: {
  number: number;
  sentence: Sentence;
  result: AiPronunciation | null;
  canRecord: boolean;
  limitMs: number;
  busy: boolean;
  onActive: (id: string | null) => void;
  speaking: PlayerProps<'SPEAKING'>['speaking'];
  cost: number;
  onScored: (result: AiPronunciation) => void;
}) {
  const t = useTranslations('student.learn.speaking');
  const errorText = useErrorMessage();
  const recorder = useRecorder();
  const score = useAiPronunciation(speaking ?? { courseId: '', activityId: '' });
  const sample = useRef<HTMLAudioElement | null>(null);
  const recording = recorder.status === 'recording';
  // Từ lúc bấm tới khi micro mở (có thể chờ người dùng cho phép): chặn bấm đúp mở hai lần thu và nhả khoá của câu khác.
  const [opening, setOpening] = useState(false);

  function listen() {
    if (sample.current) sample.current.pause();
    if (sentence.audioUrl) {
      sample.current = new Audio(sentence.audioUrl);
      void sample.current.play().catch(() => undefined);
    } else if ('speechSynthesis' in window) {
      window.speechSynthesis.cancel();
      const utterance = new SpeechSynthesisUtterance(sentence.text);
      utterance.lang = 'en-US';
      window.speechSynthesis.speak(utterance);
    }
  }

  async function record() {
    if (opening) return;
    // Đang phát mẫu thì dừng trước khi thu: micro không được thu giọng mẫu rồi chấm như giọng của em.
    sample.current?.pause();
    if ('speechSynthesis' in window) window.speechSynthesis.cancel();
    setOpening(true);
    onActive(sentence.id);
    score.reset();
    const started = await recorder.start((taken) => {
      if (!taken) {
        onActive(null);
        return;
      }
      score.mutate(
        { itemId: sentence.id, recording: taken },
        {
          onSuccess: onScored,
          onSettled: () => onActive(null),
        },
      );
    }, limitMs);
    // Không thu được (từ chối micro, trình duyệt không hỗ trợ): nhả khoá để câu khác vẫn đọc được.
    setOpening(false);
    if (!started) onActive(null);
  }

  const words = result?.words ?? [];
  const weak = words.filter((word) => wordBand(word) !== 'good');
  const creditLow = score.isError && isApiError(score.error, 'AI_CREDIT_INSUFFICIENT');
  // Hết credit giữa chừng: `useAiPronunciation` làm mới số dư nên phần "hết AI Credit" ở đầu bài hiện (một bảng cho cả bài, không lặp ở từng câu).
  return (
    <li className={`flex flex-col gap-3 p-4 lg:p-5 ${CARD}`}>
      <div className="flex items-start gap-3">
        <span className="num grid size-8 shrink-0 place-items-center rounded-lg bg-site-paper-2 font-display text-sm font-bold text-site-text-2">{number}</span>
        <p className="min-w-0 flex-1 font-display text-2xl leading-snug font-bold text-site-ink" lang="en">
          {words.length > 0
            ? words.map((word, index) => (
                <span key={`${word.text}-${index}`}>
                  {isMissed(word) ? <s className="text-site-muted decoration-4">{word.text}</s> : <span className={BAND_TEXT[wordBand(word)]}>{word.text}</span>}
                  {index < words.length - 1 ? ' ' : ''}
                </span>
              ))
            : sentence.text}
        </p>
        <button type="button" onClick={listen} aria-label={t('listen', { n: number })} className={`grid size-11 shrink-0 touch-manipulation place-items-center rounded-xl border-2 border-site-lift bg-white text-site-ink ${FOCUS}`}>
          <Volume2Icon />
        </button>
      </div>

      {speaking && canRecord ? (
        <div className="flex flex-wrap items-center gap-3">
          {recording ? (
            <button type="button" onClick={recorder.stop} className={`${BTN_ORANGE} flex h-12 items-center gap-2 rounded-xl px-5 text-[15px]`}>
              <StopIcon />
              {t('stop', { seconds: Math.ceil(recorder.elapsed / 1000), max: Math.round(limitMs / 1000) })}
            </button>
          ) : (
            <button type="button" disabled={busy || opening || score.isPending} onClick={() => void record()} className={`${BTN_NAVY} flex h-12 items-center gap-2 rounded-xl px-5 text-[15px] disabled:opacity-60`}>
              <MicIcon />
              {score.isPending ? t('scoring') : cost > 0 ? <GemCost label={result ? t('again') : t('record')} cost={cost} /> : result ? t('again') : t('record')}
            </button>
          )}
          <p role="status" className="sr-only">
            {recording ? t('recording') : score.isPending ? t('scoring') : ''}
          </p>
        </div>
      ) : null}

      {recorder.status === 'denied' ? <p role="alert" className="text-sm text-site-red-ink">{t('denied')}</p> : null}
      {recorder.status === 'unsupported' ? <p role="alert" className="text-sm text-site-red-ink">{t('unsupported')}</p> : null}
      {score.isError && !creditLow ? (
        <p role="alert" className="text-sm text-site-red-ink">
          {errorText(score.error)}
        </p>
      ) : null}

      {result ? (
        <div className="flex flex-col gap-3 rounded-xl bg-site-paper-2 p-3">
          <p className="num flex flex-wrap items-baseline gap-x-3 font-display text-lg font-bold text-site-ink">
            <span className={BAND_INK[bandOf(result.score ?? 0)]}>{t('score', { score: result.score ?? 0 })}</span>
            <span className="text-sm font-semibold text-site-text-2">{t('best', { best: result.best ?? 0 })}</span>
          </p>
          {weak.length > 0 ? (
            <ul className="flex flex-wrap gap-2" aria-label={t('weakWords')}>
              {weak.map((word, index) => (
                <li key={`${word.text}-${index}`} className={`rounded-xl border-2 px-3 py-1.5 text-sm font-semibold ${BAND_CHIP[wordBand(word)]}`}>
                  <span lang="en">{word.text}</span> {isMissed(word) ? t('missed') : <span className="num">{word.score ?? 0}</span>}
                  {(word.phonemes ?? []).length > 0 ? (
                    <span className="ml-2 inline-flex gap-1.5 font-normal">
                      {(word.phonemes ?? []).map((phoneme, i) => (
                        <span key={`${phoneme.ipa}-${i}`} className={`num ${bandOf(phoneme.score ?? 0) === 'good' ? '' : 'font-bold'}`}>
                          {slashed(phoneme.ipa)} {phoneme.score ?? 0}
                        </span>
                      ))}
                    </span>
                  ) : null}
                </li>
              ))}
            </ul>
          ) : (
            <p className="text-[15px] text-pill-positive-ink">{t('allGood')}</p>
          )}
          {(result.tips ?? []).length > 0 ? (
            <ul className="flex flex-col gap-1.5 text-[15px] text-site-text">
              {(result.tips ?? []).map((tip, index) => (
                <li key={`${tip.word}-${index}`}>
                  <span className="font-semibold" lang="en">{tip.word}</span>
                  {tip.ipa ? <span className="num text-site-text-2"> {slashed(tip.ipa)}</span> : null}: {tip.text}
                </li>
              ))}
            </ul>
          ) : null}
        </div>
      ) : null}
    </li>
  );
}
