'use client';

import { useTranslations } from 'next-intl';
import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { useAiSpeaking, useAiStatus, talkGradingOn } from '@/features/student/ui/ai/ai';
import { SpeakingGradePanel } from '@/features/student/ui/ai/SpeakingGradePanel';
import { BTN_ORANGE, CARD, FOCUS } from '@/features/student/ui/hub/styles';
import { CheckIcon, MicIcon } from '@/features/student/ui/hub/icons';
import { stop as stopReadAloud } from '../readAloud/readAloud';
import { useRecorder } from '../speaking/recorder';
import type { Activity, Answer } from '../types';
import { Clock, clockText } from './Clock';
import { HourglassIcon, InfoIcon, MicOffIcon, RecordIcon, SquareIcon } from './icons';
import { useMicLevels, Wave } from './levels';
import { checkSetOf, type Room, type RoomQuestion } from './parts';
import { ReplayBar } from './Replay';
import { useSpeakingSession, type TalkTake } from './session';
import { TalkPrompt } from './TalkPrompt';

type Talk = Extract<Activity, { type: 'TALK' }>;
type T = ReturnType<typeof useTranslations<'student.speakingRoom'>>;

/** Nút ghi âm: điện thoại là nút tròn lớn ghim đáy màn (khung 06, 07), máy tính là nút cam trong khu ghi âm. */
const DOCK = 'pointer-events-none fixed inset-x-0 bottom-0 z-20 flex justify-center pb-[calc(env(safe-area-inset-bottom)+2.75rem)] lg:static lg:w-full lg:pb-0';
const MIC_BUTTON = `pointer-events-auto relative grid size-[92px] touch-manipulation place-items-center rounded-full bg-site-orange font-display font-bold text-site-night shadow-[0_6px_0_var(--site-orange-edge)] disabled:opacity-60 lg:flex lg:h-16 lg:w-full lg:max-w-[300px] lg:items-center lg:justify-center lg:gap-2.5 lg:rounded-2xl lg:shadow-[0_5px_0_var(--site-orange-edge)] ${FOCUS}`;
const MIC_LABEL = 'absolute top-full mt-2 rounded-xl bg-white px-3 py-0.5 text-base whitespace-nowrap shadow-[0_3px_0_var(--site-lift)] lg:static lg:mt-0 lg:bg-transparent lg:p-0 lg:text-xl lg:shadow-none';
const OUTLINE = `inline-flex min-h-14 touch-manipulation items-center justify-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-5 font-display text-base font-bold text-site-ink disabled:opacity-60 ${FOCUS}`;

export const duration = (seconds: number, t: T) => (seconds >= 60 && seconds % 60 === 0 ? t('minutes', { count: seconds / 60 }) : t('seconds', { count: seconds }));

/** Đề không có phòng nói (xem trước ở Studio và Kho Moov): chỉ đề và giờ, không ghi âm. */
export function TalkPreview({ activity }: { activity: Talk }) {
  const t = useTranslations('student.speakingRoom');
  return (
    <div className="flex flex-col gap-4">
      <TalkPrompt activity={activity} />
      <p className="num text-sm text-site-muted">
        {activity.prepSeconds > 0 ? `${t('prepStep', { time: duration(activity.prepSeconds, t) })} · ` : ''}
        {t('talkStep', { time: duration(activity.talkSeconds, t) })}
      </p>
    </div>
  );
}

/**
 * Một câu nói tự do (khung 01–03, 05–08): chuẩn bị (đếm ngược, bỏ qua khi 0 giây), đang nói, nghe lại và tự kiểm. Hết giờ chuẩn bị KHÔNG tự ghi âm: em phải bấm "Nói luôn". Bản ghi chỉ nằm
 * trong `SpeakingSession` (bộ nhớ trình duyệt); nộp bài chỉ gửi `{done, seconds}`, không có điểm vào tiến độ. Bản ghi chỉ rời máy khi em bấm "AI chấm bài nói" (`SpeakingGradePanel`,
 * khi Moov mở); khi nút đó có hiện thì không chữ nào ở đây được nói bản ghi chỉ ở máy em.
 */
export function TalkPlayer({
  activity,
  activityId,
  onChange,
  submitting,
  submitted,
  isLast,
  onFinish,
  onSkip,
}: {
  activity: Talk;
  activityId: string;
  onChange: (answer: Answer | null) => void;
  submitting: boolean;
  /** Đã nộp (hay đã giữ trên máy chờ gửi): ẩn nút của player, phần còn lại do màn bài học lo. */
  submitted: boolean;
  isLast: boolean;
  onFinish: (answer: Answer) => void;
  /** Không có micro: đi tiếp mà không nộp. */
  onSkip: () => void;
}) {
  const t = useTranslations('student.speakingRoom');
  const session = useSpeakingSession();
  const recorder = useRecorder();
  const [left, setLeft] = useState(activity.prepSeconds);
  const [notes, setNotes] = useState('');
  const [opening, setOpening] = useState(false);
  const [empty, setEmpty] = useState(false);
  const [checks, setChecks] = useState<Record<number, boolean>>({});
  // Bấm một nút rồi nút đó biến mất: đưa focus sang nút chính của bước mới, để dùng bàn phím không bị rơi về đầu trang.
  const moveFocus = useRef(false);
  const focusHere = useCallback((node: HTMLElement | null) => {
    if (!node || !moveFocus.current || node.offsetParent === null) return;
    moveFocus.current = false;
    node.focus({ preventScroll: true });
  }, []);

  const take = session?.talks[activityId];
  const recording = recorder.status === 'recording';
  const step = recording ? 'speak' : take ? 'review' : 'prep';
  const blocked = recorder.status === 'denied' || recorder.status === 'unsupported';
  const counting = step === 'prep' && !blocked && left > 0;
  useEffect(() => {
    if (!counting) return;
    const timer = window.setTimeout(() => setLeft((value) => value - 1), 1000);
    return () => window.clearTimeout(timer);
  }, [counting, left]);
  const setHeader = session?.setRecording;
  useEffect(() => {
    setHeader?.(recording);
    return () => setHeader?.(false);
  }, [recording, setHeader]);

  const levels = useMicLevels(recorder.stream, 60);
  const aiStatus = useAiStatus().data;
  // Câu này có nút "AI chấm bài nói" không: đổi các câu nói về điểm và nơi bản ghi nằm.
  const gradable = !!useAiSpeaking(session?.courseId ?? '', activityId, !!session && talkGradingOn(aiStatus, session.room.system)).state.data?.available;
  if (!session) return <TalkPreview activity={activity} />;
  const { room } = session;
  const question = room.questions.find((item) => item.activityId === activityId);
  if (!question) return <TalkPreview activity={activity} />;

  async function speakNow() {
    if (opening || !session) return;
    stopReadAloud();
    document.querySelectorAll('audio').forEach((element) => element.pause());
    setOpening(true);
    setEmpty(false);
    onChange(null);
    moveFocus.current = true;
    await recorder.start((taken) => {
      moveFocus.current = true;
      if (!taken) {
        setEmpty(true);
        return;
      }
      setChecks({});
      session.saveTalk(activityId, taken.blob, Math.min(activity.talkSeconds, Math.max(1, Math.round(taken.durationMs / 1000))), taken.durationMs);
    }, activity.talkSeconds * 1000);
    setOpening(false);
  }

  const image = activity.prompt.some((block) => block.type === 'IMAGE');
  const elapsed = Math.min(activity.talkSeconds, Math.floor(recorder.elapsed / 1000));
  const status = recording ? t('recording') : step === 'review' && take ? t('recorded', { time: clockText(take.seconds) }) : activity.prepSeconds > 0 && left === 0 ? t('prepOver') : '';
  const alert = empty ? t('emptyTake') : null;
  const live = (
    <p role="status" className="sr-only">
      {status}
    </p>
  );

  if (step === 'review' && take) {
    return (
      <>
        {live}
        <Review
          activity={activity}
          question={question}
          room={room}
          activityId={activityId}
          gradable={gradable}
          take={take}
          checks={checks}
          onCheck={(index, value) => setChecks((old) => ({ ...old, [index]: value }))}
          notice={blocked ? t('micLost') : alert}
          headingRef={focusHere}
          footer={
            submitted ? null : (
              <div className="fixed inset-x-0 bottom-0 z-20 flex gap-3 border-t-2 border-site-lift bg-white px-4 pt-3 pb-[max(env(safe-area-inset-bottom),0.75rem)] lg:static lg:mt-auto lg:justify-between lg:border-0 lg:bg-transparent lg:p-0 lg:pt-4">
                <button type="button" onClick={() => void speakNow()} disabled={opening || submitting} className={`${OUTLINE} flex-1 lg:flex-none`}>
                  <MicIcon />
                  {t('again')}
                </button>
                <button type="button" onClick={() => onFinish({ done: true, seconds: take.seconds })} disabled={submitting} aria-busy={submitting} className={`${BTN_ORANGE} flex-1 disabled:opacity-60 lg:min-w-56 lg:flex-none`}>
                  {nextLabel(room, question, isLast, t)}
                </button>
              </div>
            )
          }
        />
      </>
    );
  }

  const notesCard =
    activity.cues.length > 0 ? (
      <label className={`order-3 flex flex-col gap-2 p-4 ${CARD}`}>
        <span className="flex flex-wrap items-baseline justify-between gap-x-3">
          <span className="font-display text-lg font-bold text-site-ink">{t('notes')}</span>
          {recording ? null : <span className="text-sm text-site-text-2">{t('notesHint')}</span>}
        </span>
        <textarea
          value={notes}
          onChange={(event) => setNotes(event.target.value)}
          rows={recording ? 3 : 5}
          spellCheck={false}
          className={`w-full resize-y rounded-2xl border-2 border-site-line-2 bg-white px-4 py-3 text-base leading-8 text-site-ink ${FOCUS}`}
        />
      </label>
    ) : null;

  let panel: ReactNode;
  if (step === 'speak') {
    panel = (
      <>
        <span className="hidden min-h-11 items-center gap-2.5 rounded-2xl bg-site-red-ink px-4 font-display text-[17px] font-bold text-white lg:inline-flex">
          <RecordIcon />
          {t('recording')}
        </span>
        <div className="hidden lg:block">
          <Clock seconds={elapsed} fraction={recorder.elapsed / 1000 / activity.talkSeconds} tone="record" className="size-72" textClass="text-6xl">
            <p className="num mt-2 text-base font-semibold text-site-text-2">{t('spoken', { max: clockText(activity.talkSeconds) })}</p>
          </Clock>
        </div>
        <div className="w-full lg:hidden">
          <p className="num font-display font-bold text-site-ink">
            <span role="timer" className="text-5xl">
              {clockText(elapsed)}
            </span>
            <span className="text-xl text-site-text-2"> / {clockText(activity.talkSeconds)}</span>
          </p>
          <div aria-hidden="true" className="mt-2 h-2.5 overflow-hidden rounded-full bg-site-lift">
            <div className="h-full rounded-full bg-site-red-ink" style={{ width: `${Math.min(100, (recorder.elapsed / 10 / activity.talkSeconds))}%` }} />
          </div>
        </div>
        <Wave levels={levels} count={60} className="h-14 lg:h-20" />
        <MicDock buttonRef={focusHere} label={t('finishTalk')} icon={<SquareIcon />} onClick={recorder.stop} />
        <p className="hidden text-sm text-site-text-2 lg:block">{t('autoStop', { time: clockText(activity.talkSeconds) })}</p>
      </>
    );
  } else if (blocked) {
    panel = (
      <>
        <span className="grid size-16 place-items-center rounded-full bg-site-orange-soft text-site-orange-ink">
          <MicOffIcon size={32} />
        </span>
        <p role="alert" className="max-w-sm text-base text-site-text">
          {recorder.status === 'unsupported' ? t('unsupported') : recorder.missing ? t('noMicText') : t('micLost')}
        </p>
        <div className="flex w-full flex-col items-center gap-3">
          {recorder.status === 'denied' ? (
            <button type="button" onClick={() => void speakNow()} className={`${BTN_ORANGE} w-full max-w-[300px]`}>
              {t('retryMic')}
            </button>
          ) : null}
          <button type="button" onClick={onSkip} className={`${OUTLINE} w-full max-w-[300px]`}>
            {t('skip')}
          </button>
        </div>
      </>
    );
  } else {
    const prep = activity.prepSeconds > 0;
    panel = (
      <>
        {prep && (image || activity.info.length > 0) ? (
          <ul className="hidden w-full flex-col gap-3 text-left lg:flex">
            <li aria-current="step" className="num flex min-h-13 items-center gap-3 rounded-2xl border-2 border-site-navy bg-site-cyan-soft px-4 font-display font-bold text-site-ink">
              <HourglassIcon />
              <span className="flex-1">{t('prepStep', { time: duration(activity.prepSeconds, t) })}</span>
              <span className="text-sm text-site-text-2">{left > 0 ? t('running') : t('over')}</span>
            </li>
            <li className="num flex min-h-13 items-center gap-3 rounded-2xl border-2 border-site-lift px-4 font-display font-bold text-site-ink">
              <MicIcon />
              <span className="flex-1">{t('talkStep', { time: duration(activity.talkSeconds, t) })}</span>
              <span className="text-sm text-site-text-2">{t('upNext')}</span>
            </li>
          </ul>
        ) : null}
        <div className="flex w-full items-center gap-4 text-left lg:flex-col lg:text-center">
          {prep ? (
            <Clock seconds={left} fraction={left / activity.prepSeconds} tone="prep" className={image ? 'size-28 lg:size-56' : 'size-28 lg:size-72'} textClass="text-3xl lg:text-6xl">
              <p className="num mt-2 hidden text-base font-semibold text-site-text-2 lg:block">{t('prepLeft', { time: duration(activity.prepSeconds, t) })}</p>
            </Clock>
          ) : (
            <span className="grid size-20 shrink-0 place-items-center rounded-full bg-site-cyan-soft text-site-navy lg:size-28">
              <MicIcon size={40} />
            </span>
          )}
          <div className="min-w-0 lg:order-first">
            <p className="font-display text-lg font-bold text-site-ink lg:text-2xl">{!prep ? t('ready') : left > 0 ? t('preparing') : t('prepDone')}</p>
          </div>
          <p className="sr-only">{t('talkStep', { time: duration(activity.talkSeconds, t) })}</p>
        </div>
        <p className="max-w-md text-[15px] text-site-text-2">{prep ? t('prepNote') : t('readyNote', { time: duration(activity.talkSeconds, t) })}</p>
        {image ? (
          <div className="hidden w-full text-left lg:block">
            <p className="font-display text-lg font-bold text-site-ink">{t('pictureTitle')}</p>
            <p className="text-base text-site-text-2">{t('pictureHint')}</p>
            <p className="mt-3 text-sm text-site-text-2">{gradable ? t('aiShort') : t('unscoredShort')}</p>
          </div>
        ) : null}
        {alert ? (
          <p role="alert" className="text-sm font-semibold text-site-red-ink">
            {alert}
          </p>
        ) : null}
        <MicDock buttonRef={focusHere} label={t('speakNow')} icon={<MicIcon />} onClick={() => void speakNow()} disabled={opening} />
      </>
    );
  }

  return (
    <div className={`flex flex-col gap-3 pb-36 lg:grid lg:items-stretch lg:gap-6 lg:pb-0 ${image ? 'lg:grid-cols-[minmax(0,1fr)_440px]' : 'lg:grid-cols-2'}`}>
      {live}
      <div className="contents lg:flex lg:min-w-0 lg:flex-col lg:gap-4">
        <div className={`order-1 p-4 lg:p-6 ${CARD} ${notesCard ? '' : 'lg:flex-1'}`}>
          <TalkPrompt activity={activity} />
        </div>
        {notesCard}
      </div>
      <div className={`order-2 flex flex-col p-4 lg:p-6 ${CARD}`}>
        {/* Đề dài (bảng thông tin) thì khu ghi âm đi theo khi cuộn, nút không tụt khỏi màn hình. */}
        <div className="flex flex-col items-center gap-4 text-center lg:sticky lg:top-4 lg:max-h-[calc(100dvh-12rem)] lg:flex-1 lg:gap-5 lg:overflow-y-auto lg:[justify-content:safe_center]">{panel}</div>
      </div>
      {/* Đã chấm rồi mà tải lại trang: bản ghi mất nhưng kết quả còn. */}
      {step === 'prep' ? <SpeakingGradePanel activityId={activityId} maxSeconds={activity.talkSeconds} className="order-4 bg-white lg:col-span-2" /> : null}
    </div>
  );
}

function MicDock({ buttonRef, label, icon, onClick, disabled = false }: { buttonRef: (node: HTMLElement | null) => void; label: string; icon: ReactNode; onClick: () => void; disabled?: boolean }) {
  return (
    <div className={DOCK}>
      <button ref={buttonRef} type="button" onClick={onClick} disabled={disabled} className={MIC_BUTTON}>
        <span aria-hidden="true" className="grid place-items-center [&>svg]:size-9 lg:[&>svg]:size-6">
          {icon}
        </span>
        <span className={MIC_LABEL}>{label}</span>
      </button>
    </div>
  );
}

function nextLabel(room: Room, question: RoomQuestion, isLast: boolean, t: T) {
  if (isLast) return t('finishSet');
  const next = room.questions[question.no];
  if (next?.kind === 'IELTS_2' || next?.kind === 'IELTS_3') {
    if (next.kind !== question.kind) return t('toPart', { n: next.kind === 'IELTS_2' ? 2 : 3 });
  }
  return t('nextQuestion');
}

/** Nghe lại và tự kiểm (khung 03, 08). Máy rộng có cột phải: danh sách câu cùng phần, hay đề khi đề có tranh, thẻ, thông tin. */
function Review({
  activity,
  question,
  room,
  activityId,
  gradable,
  take,
  checks,
  onCheck,
  notice,
  headingRef,
  footer,
}: {
  activity: Talk;
  question: RoomQuestion;
  room: Room;
  activityId: string;
  gradable: boolean;
  take: TalkTake;
  checks: Record<number, boolean>;
  onCheck: (index: number, value: boolean) => void;
  notice: string | null;
  headingRef: (node: HTMLElement | null) => void;
  footer: ReactNode;
}) {
  const t = useTranslations('student.speakingRoom');
  const session = useSpeakingSession();
  const set = checkSetOf(question.kind);
  const part = room.parts.find((item) => item.questions.includes(question));
  const siblings = part?.questions ?? [question];
  const list = siblings.length > 1 && activity.cues.length === 0 && activity.info.length === 0 && !activity.prompt.some((block) => block.type === 'IMAGE');
  return (
    <div className="flex flex-col gap-3 pb-24 lg:grid lg:grid-cols-[minmax(0,1fr)_420px] lg:items-stretch lg:gap-6 lg:pb-0">
      <section className={`flex flex-col gap-4 p-4 lg:p-8 ${CARD}`}>
        <div>
          <p className="num font-display text-[15px] font-bold text-site-text-2">{t('inPart', { n: siblings.indexOf(question) + 1, total: siblings.length })}</p>
          <h3 ref={headingRef} tabIndex={-1} className={`font-display text-xl leading-snug font-bold text-site-ink lg:text-[28px] ${FOCUS}`} lang="en">
            {question.text}
          </h3>
        </div>
        <ReplayBar url={take.url} seconds={take.seconds} />
        <p className="flex gap-3 rounded-2xl bg-site-cyan-soft px-4 py-3 text-[15px] text-site-cyan-ink">
          <InfoIcon className="mt-0.5 shrink-0" />
          <span>
            <b>{gradable ? t('staysAsk') : t('unscored')}</b> {gradable ? t('askDetail') : t('unscoredDetail')}
          </span>
        </p>
        <SpeakingGradePanel key={activityId} activityId={activityId} take={take} maxSeconds={activity.talkSeconds} />
        {notice ? (
          <p role="alert" className="text-sm font-semibold text-site-red-ink">
            {notice}
          </p>
        ) : null}
        <div>
          <h4 className="font-display text-lg font-bold text-site-ink">{t('selfCheck')}</h4>
          <ul>
            {([1, 2, 3] as const).map((n) => (
              <li key={n} className="flex flex-col gap-2 border-b border-site-lift py-3 lg:flex-row lg:items-center lg:justify-between lg:gap-4">
                <p id={`check-${n}`} className="text-base text-site-ink">
                  {t(`checks.${set}.q${n}`, { count: activity.cues.length })}
                </p>
                <div role="group" aria-labelledby={`check-${n}`} className="flex shrink-0 gap-2">
                  {([true, false] as const).map((value) => {
                    const on = checks[n] === value;
                    return (
                      <button
                        key={String(value)}
                        type="button"
                        aria-pressed={on}
                        onClick={() => onCheck(n, value)}
                        className={`inline-flex h-11 w-28 touch-manipulation items-center justify-center gap-1.5 rounded-2xl border-2 font-display text-[15px] font-bold ${on ? 'border-site-navy bg-site-navy text-white' : 'border-site-line-2 bg-white text-site-ink'} ${FOCUS}`}
                      >
                        {on ? <CheckIcon size={16} /> : null}
                        {value ? t('yes') : t('no')}
                      </button>
                    );
                  })}
                </div>
              </li>
            ))}
          </ul>
          <p role="status" className="mt-3 text-[15px] text-site-text-2">
            {Object.values(checks).includes(false) ? t('tryAgain') : ''}
          </p>
        </div>
        {footer}
      </section>
      <aside className={`hidden p-6 lg:block ${CARD}`}>
        {list ? (
          <>
            <h4 className="mb-3 font-display text-xl font-bold text-site-ink">{t('partQuestions')}</h4>
            <ol className="flex flex-col gap-2">
              {siblings.map((item, index) => {
                const current = item === question;
                const done = item.type === 'TALK' ? !!session?.talks[item.activityId] : !!session?.reads[item.activityId];
                return (
                  <li key={item.activityId}>
                    <button
                      type="button"
                      aria-current={current ? 'step' : undefined}
                      onClick={() => session?.goTo(item.index)}
                      className={`flex w-full touch-manipulation gap-3 rounded-2xl border-2 px-3 py-3 text-left ${current ? 'border-site-navy bg-site-cyan-soft' : 'border-transparent'} ${FOCUS}`}
                    >
                      <span className={`num grid size-8 shrink-0 place-items-center rounded-lg font-display text-sm font-bold ${current ? 'bg-site-navy text-white' : 'bg-site-paper-2 text-site-ink'}`}>{index + 1}</span>
                      <span className="min-w-0">
                        <span lang="en" className="line-clamp-2 block text-base text-site-ink">
                          {item.text}
                        </span>
                        <span className={`mt-1.5 inline-flex items-center gap-1 rounded-lg px-2.5 py-1 font-display text-[13px] font-bold ${done ? 'bg-pill-positive-bg text-pill-positive-ink' : 'bg-site-paper-2 text-site-text-2'}`}>
                          {done ? <CheckIcon size={14} /> : null}
                          {done ? t('saved') : t('notYet')}
                        </span>
                      </span>
                    </button>
                  </li>
                );
              })}
            </ol>
          </>
        ) : (
          <TalkPrompt activity={activity} />
        )}
      </aside>
    </div>
  );
}
