'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useEffect, useState } from 'react';
import { talkGradingOn, useAiStatus } from '../ai/ai';
import { useRecorder } from '@/features/activities/speaking/recorder';
import { BookOpenIcon, InfoIcon, LockIcon, MicOffIcon, RefreshIcon, UploadIcon } from '@/features/activities/talk/icons';
import { useMicLevels } from '@/features/activities/talk/levels';
import type { Room } from '@/features/activities/talk/parts';
import { ReplayBar } from '@/features/activities/talk/Replay';
import { CheckIcon, ClockIcon, MicIcon } from '../hub/icons';
import { BTN_ORANGE, FOCUS } from '../hub/styles';
import { PANEL, RoomShell, Tag } from './chrome';

/** Đã thử micro trong tab này thì đề sau không hỏi lại. */
const KEY = 'moov:speaking-mic';
const TEST_MS = 3000;
const BARS = 20;
/** Mức (0 đến 1) coi là nghe thấy giọng: chỉ để khen hay nhắc trên màn thử, không chặn gì. */
const HEARD = 0.15;

export function micChecked(): boolean {
  try {
    return sessionStorage.getItem(KEY) === '1';
  } catch {
    return false;
  }
}

function markChecked() {
  try {
    sessionStorage.setItem(KEY, '1');
  } catch {
    // Trình duyệt chặn bộ nhớ: lần sau hỏi lại, không sao.
  }
}

type Browser = 'ios' | 'android' | 'firefox' | 'safari' | 'chrome';

function browserKind(): Browser {
  const agent = navigator.userAgent;
  if (/iPhone|iPad|iPod/.test(agent)) return 'ios';
  if (/Android/.test(agent)) return 'android';
  if (/Firefox\//.test(agent)) return 'firefox';
  return /Chrome\/|Edg\//.test(agent) ? 'chrome' : 'safari';
}

/** Màn thử micro trước khi vào đề nói (khung 00) và màn micro bị chặn hay không có (khung 09). Bản ghi thử chỉ nằm trên máy. */
export function MicCheck({ courseId, title, room, onDone }: { courseId: string; title: string; room: Room; onDone: () => void }) {
  const t = useTranslations('student.speakingRoom');
  const recorder = useRecorder();
  const levels = useMicLevels(recorder.stream, BARS);
  const [sample, setSample] = useState<{ url: string; seconds: number } | null>(null);
  const [peak, setPeak] = useState(0);
  const [empty, setEmpty] = useState(false);
  const [opening, setOpening] = useState(false);
  useEffect(() => () => (sample ? URL.revokeObjectURL(sample.url) : undefined), [sample]);
  const loudest = levels.length > 0 ? Math.max(...levels) : 0;
  if (loudest > peak) setPeak(loudest);
  const recording = recorder.status === 'recording';
  // Đề có câu nói tự do và Moov mở AI chấm: bản ghi được gửi đi khi em bấm chấm, không nói "chỉ ở máy em" nữa.
  const ai = useAiStatus().data;
  const canAsk = talkGradingOn(ai, room.system) && room.questions.some((question) => question.type === 'TALK');

  async function test() {
    if (opening) return;
    setOpening(true);
    setSample(null);
    setPeak(0);
    setEmpty(false);
    await recorder.start((taken) => {
      if (!taken) setEmpty(true);
      else setSample({ url: URL.createObjectURL(taken.blob), seconds: Math.max(1, Math.round(taken.durationMs / 1000)) });
    }, TEST_MS);
    setOpening(false);
  }

  // Đề có câu đọc to thì có bản ghi được gửi đi chấm: không treo nhãn "chỉ ở máy em" cho cả đề, câu giải thích ở cuối thẻ nói rõ từng loại.
  const hasReadAloud = room.questions.some((question) => question.type === 'SPEAKING');
  const localTag = hasReadAloud ? null : canAsk ? <Tag icon={<UploadIcon size={16} />}>{t('sendOnAsk')}</Tag> : <Tag icon={<LockIcon size={16} />}>{t('localOnly')}</Tag>;

  if (recorder.status === 'denied' || recorder.status === 'unsupported') {
    const unsupported = recorder.status === 'unsupported';
    const missing = !unsupported && recorder.missing;
    const browser = unsupported || missing ? null : browserKind();
    return (
      <RoomShell courseId={courseId} title={t('practiceTitle')}>
        <main className="mx-auto flex w-full max-w-xl flex-1 flex-col justify-center gap-3 px-3.5 py-4">
          <div role="alert" className={`flex flex-col items-center gap-2 text-center ${PANEL}`}>
            <span className="grid size-17 place-items-center rounded-full bg-site-orange-soft text-site-orange-ink">
              <MicOffIcon size={36} />
            </span>
            <h1 className="font-display text-2xl font-bold text-site-ink">
              {unsupported ? t('unsupportedTitle') : missing ? t('noMicTitle') : t('blockedTitle')}
            </h1>
            <p className="text-base text-site-text-2">{unsupported ? t('unsupported') : missing ? t('noMicText') : t('blockedText')}</p>
          </div>
          {browser ? (
            <div className={PANEL}>
              <ol className="flex flex-col gap-4">
                {([1, 2, 3] as const).map((n) => (
                  <li key={n} className="flex gap-3">
                    <span aria-hidden="true" className="num grid size-8 shrink-0 place-items-center rounded-lg bg-site-navy font-display font-bold text-white">
                      {n}
                    </span>
                    <div>
                      <p className="font-display text-[17px] font-bold text-site-ink">{n === 3 ? t('micSteps.backTitle') : t(`micSteps.${browser}.title${n}`)}</p>
                      <p className="text-base text-site-text-2">{n === 3 ? t('micSteps.backText') : t(`micSteps.${browser}.text${n}`)}</p>
                    </div>
                  </li>
                ))}
              </ol>
              <p className="mt-4 border-t border-site-lift pt-3 text-center text-sm text-site-text-2">{t('micSteps.help')}</p>
            </div>
          ) : null}
          {unsupported ? null : (
            <button type="button" onClick={() => void test()} disabled={opening} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
              <RefreshIcon />
              {t('retry')}
            </button>
          )}
          <button type="button" onClick={onDone} className={`inline-flex min-h-13 w-full items-center justify-center gap-2 rounded-2xl border-2 border-site-lift bg-white font-display font-bold text-site-ink ${FOCUS}`}>
            <BookOpenIcon />
            {t('lookFirst')}
          </button>
        </main>
      </RoomShell>
    );
  }

  const shown = recording ? (levels[levels.length - 1] ?? 0) : peak;
  const filled = Math.round(Math.min(1, shown) * BARS);
  const tested = !!sample;
  const minutes = (seconds: number) => Math.max(1, Math.round(seconds / 60));
  const partSeconds = room.parts.map((part) => part.questions.reduce((sum, question) => sum + question.seconds, 0));
  return (
    <RoomShell courseId={courseId} title={title} tag={localTag}>
      <main className="mx-auto grid w-full max-w-[1280px] flex-1 grid-cols-[minmax(0,1fr)] content-center gap-3 px-3.5 py-4 lg:grid-cols-[minmax(0,1.15fr)_minmax(0,1fr)] lg:gap-6 lg:px-7">
        <section className={`flex flex-col gap-4 ${PANEL} lg:p-8`}>
          <div>
            <h1 className="font-display text-2xl font-bold text-site-ink lg:text-[30px]">{t('micTitle')}</h1>
            <p className="text-base text-site-text-2">{t('micIntro')}</p>
          </div>
          <div className="flex items-center gap-4">
            <img src="/site/mascot-speak.webp" alt="" width={96} height={128} className="h-24 w-auto shrink-0 lg:h-32" />
            <p lang="en" className="rounded-[20px] border-2 border-site-line-2 bg-site-paper-2 px-5 py-4 font-display text-lg font-bold text-site-ink lg:text-[22px]">
              Hello! I am ready to practise my speaking today.
            </p>
          </div>
          <div className="flex min-h-8 flex-wrap items-center justify-between gap-2">
            <p className="flex items-center gap-2 font-display font-bold text-site-ink">
              <MicIcon />
              {t('level')}
            </p>
            <p role="status">
              {tested && peak >= HEARD ? (
                <span className="inline-flex items-center gap-1.5 rounded-lg bg-pill-positive-bg px-3 py-1 font-display text-[13px] font-bold text-pill-positive-ink">
                  <CheckIcon size={16} />
                  {t('heard')}
                </span>
              ) : tested ? (
                <span className="inline-block rounded-lg bg-site-orange-soft px-3 py-1 text-sm font-semibold text-site-orange-ink">{t('tooQuiet')}</span>
              ) : recording ? (
                <span className="text-sm font-semibold text-site-text-2">{t('testing')}</span>
              ) : null}
            </p>
          </div>
          <div aria-hidden="true" className="flex h-15 items-end gap-1">
            {Array.from({ length: BARS }, (_, i) => (
              <span key={i} className={`flex-1 rounded-md ${i < filled ? 'bg-site-navy' : 'bg-site-lift'}`} style={{ height: `${36 + (i * 64) / (BARS - 1)}%` }} />
            ))}
          </div>
          {sample ? (
            <>
              <ReplayBar url={sample.url} seconds={sample.seconds} />
              <div className="flex flex-wrap items-center gap-3">
                <button type="button" onClick={() => void test()} disabled={opening} className={`inline-flex min-h-12 items-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-4 font-display font-bold text-site-ink ${FOCUS}`}>
                  <RefreshIcon />
                  {t('retry')}
                </button>
                <p className="text-sm text-site-text-2">{t('micTip')}</p>
              </div>
            </>
          ) : (
            <>
              {empty ? (
                <p role="alert" className="text-sm font-semibold text-site-red-ink">
                  {t('emptyTake')}
                </p>
              ) : null}
              <button type="button" onClick={() => void test()} disabled={opening || recording} className={`${BTN_ORANGE} w-full disabled:opacity-60 sm:w-auto sm:self-start`}>
                <MicIcon />
                {recording ? t('testing') : t('startTest')}
              </button>
              {empty ? (
                <button type="button" onClick={onDone} className={`min-h-11 self-start font-display font-bold text-site-navy underline ${FOCUS}`}>
                  {t('lookFirst')}
                </button>
              ) : null}
            </>
          )}
        </section>
        <section className={`flex flex-col gap-4 ${PANEL} lg:p-8`}>
          <div>
            <h2 className="font-display text-[22px] font-bold text-site-ink">{t('today')}</h2>
            <p className="num text-base text-site-text-2">{t('todaySummary', { parts: room.parts.length, questions: room.questions.length, minutes: minutes(partSeconds.reduce((sum, value) => sum + value, 0)) })}</p>
          </div>
          <ol>
            {room.parts.map((part, index) => (
              <li key={part.questions[0].activityId} className="flex items-center gap-3 border-b border-site-lift py-3">
                <span aria-hidden="true" className="num grid size-8 shrink-0 place-items-center rounded-lg bg-site-paper-2 font-display text-sm font-bold text-site-ink">
                  {index + 1}
                </span>
                <div className="min-w-0 flex-1">
                  <p className="font-display text-[17px] font-bold text-site-ink">{t(`partTitle.${part.kind}`)}</p>
                  <p className="text-[15px] text-site-text-2">{t(`partAbout.${part.kind}`)}</p>
                </div>
                <span className="num inline-flex shrink-0 items-center gap-1.5 rounded-lg bg-site-paper-2 px-2.5 py-1 font-display text-[13px] font-bold text-site-text-2">
                  <ClockIcon size={15} />
                  {t('aboutMinutes', { count: minutes(partSeconds[index]) })}
                </span>
              </li>
            ))}
          </ol>
          <p className="flex gap-3 rounded-2xl bg-site-cyan-soft px-4 py-3 text-[15px] text-site-cyan-ink">
            <InfoIcon className="mt-0.5 shrink-0" />
            <span>
              <b>{canAsk ? t('askDetail') : t('stays')}</b> {canAsk ? t('aiShort') : t('unscoredShort')}
              {hasReadAloud ? ` ${t('aloudSent')}` : ''}
            </span>
          </p>
          <button
            type="button"
            disabled={!tested}
            onClick={() => {
              markChecked();
              onDone();
            }}
            className={`${BTN_ORANGE} mt-auto w-full disabled:opacity-50`}
          >
            {t('begin')}
          </button>
        </section>
      </main>
    </RoomShell>
  );
}
