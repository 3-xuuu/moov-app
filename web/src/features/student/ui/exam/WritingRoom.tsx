'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { useEffect, useId, useRef, useState, useSyncExternalStore, type ReactNode } from 'react';
import { flushSync } from 'react-dom';
import { BlockView } from '@/features/activities/BlockView';
import { isMaterial, type Answer } from '@/features/activities/types';
import { ExpandIcon, InfoIcon, TypeIcon } from '@/features/activities/writing/icons';
import { PaneTabs, tabCount, type Pane } from '@/features/activities/writing/PaneTabs';
import { ShortfallDialog } from '@/features/activities/writing/ShortfallDialog';
import { shortOnes, ShortfallText, useShortfallTitle } from '@/features/activities/writing/ShortfallText';
import { WordMeter } from '@/features/activities/writing/WordMeter';
import { countWords, writingStatus } from '@/features/activities/writing/words';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { ArrowRightIcon, CheckIcon, XIcon } from '../hub/icons';
import { BTN_ORANGE, FOCUS } from '../hub/styles';
import { clockText } from './clock';
import type { useEssays } from './essays';
import type { ExamActivity, ExamState } from './model';
import type { RoomTask } from './writingTasks';

const BOX = 'flex h-12 shrink-0 touch-manipulation items-center justify-center gap-2 rounded-2xl border-2 border-site-lift bg-white font-display font-bold text-site-ink';
const CHIP = 'flex h-12 shrink-0 items-center gap-2 rounded-2xl px-3 font-display text-sm font-bold lg:px-4';

/**
 * Phòng viết của đề mà phần đang làm chỉ có bài viết (mockup 80, khung 02 tới 08). Máy tính: đề bên trái (cuộn riêng), bài viết bên phải; điện thoại: hai tab, đổi tab không mất chữ vì chữ nằm ở
 * `ExamScreen`. Đồng hồ, lưu nháp, nộp và khoá phần là của `ExamScreen`: ở đây chỉ hiện và hỏi lại khi bài còn trống hay thiếu chữ.
 */
export function WritingRoom({
  title,
  tasks,
  plan,
  currentIndex,
  essays,
  onChange,
  sections,
  renderMaterial,
  timer,
  seconds,
  status,
  isLastSection,
  online,
  busy,
  advancing,
  error,
  onSubmit,
  onLeave,
  bandScored,
}: {
  title: string;
  tasks: RoomTask[];
  /** Đề chấm theo band IELTS. */
  bandScored: boolean;
  /** Đề chia phần: các phần theo thứ tự (chỉ đi tới). */
  plan: { name?: string; status?: string }[] | null;
  currentIndex: number;
  essays: ReturnType<typeof useEssays>;
  /** Lưu nháp (`ExamScreen`). */
  onChange: (id: string, answer: Answer | null) => void;
  sections: NonNullable<ExamState['sections']>;
  /** Tài liệu của đề; mọi tài liệu luôn mount để chỉ báo "đã xem" một lần, `active` là phần đang xem. */
  renderMaterial: (activity: ExamActivity, active: boolean) => ReactNode;
  timer: ReactNode;
  seconds: number | null;
  status: 'saved' | 'saving' | 'unsaved' | 'offline';
  isLastSection: boolean;
  online: boolean;
  busy: boolean;
  advancing: boolean;
  error: string | null;
  /** Nộp bài (phần cuối) hoặc sang phần kế. */
  onSubmit: () => void;
  /** Em xác nhận rời phòng thi. */
  onLeave: () => void;
}) {
  const t = useTranslations('student.writingRoom');
  const tExam = useTranslations('student.exam');
  const format = useFormatter();
  const shortfallTitle = useShortfallTitle();
  const id = useId();
  const area = useRef<HTMLTextAreaElement>(null);
  const [leaving, setLeaving] = useState(false);
  const { text, savedAt } = essays;
  // Mở lại giữa chừng thì vào bài đầu tiên chưa xong.
  const [index, setIndex] = useState(() => Math.max(0, tasks.findIndex((task) => writingStatus(text(task.id), task.minWords) !== 'complete')));
  const [pane, setPane] = useState<Pane>(() => (tasks.some((task) => text(task.id)) ? 'write' : 'prompt'));
  const [asking, setAsking] = useState(false);
  // Điện thoại: thanh câu cuộn ngang, câu hay phần đang làm phải nằm trong tầm nhìn.
  const steps = useRef<HTMLDivElement>(null);
  useEffect(() => {
    steps.current?.querySelector('[aria-current="step"]')?.scrollIntoView({ block: 'nearest', inline: 'nearest' });
  }, [index, currentIndex]);
  const task = tasks[Math.min(index, tasks.length - 1)];
  if (!task) return null;
  const value = text(task.id);
  const next = tasks[index + 1];
  const drafts = tasks.map((entry) => ({ id: entry.id, title: entry.title, text: text(entry.id), minWords: entry.minWords }));
  const short = shortOnes(drafts);
  const planned = plan !== null && plan.length > 1;
  // Cặp IELTS: đề chấm theo band và hai bài đòi 150 và 250 chữ. Task 2 tính hệ số 2 (`ExamScoring`), giờ gợi ý 20 và 40 phút. Đề khác cũng có thể đòi đúng hai số đó.
  const minimums = tasks.map((entry) => entry.minWords).sort((a, b) => (a ?? 0) - (b ?? 0));
  const ielts = bandScored && tasks.length === 2 && minimums[0] === 150 && minimums[1] === 250;
  const first = tasks.find((entry) => entry.minWords === 150);
  const submitLabel = !online ? tExam('waitingNetwork') : tExam(isLastSection ? 'submit' : 'nextSection');
  const submitClass = short.length === 0 ? `${BTN_ORANGE} h-12 px-6 text-base disabled:opacity-60` : `${BOX} px-5 disabled:opacity-60 ${FOCUS}`;
  const submitButton = (className: string) => (
    <button type="button" disabled={busy || !online} onClick={() => (!isLastSection || short.length > 0 ? setAsking(true) : onSubmit())} className={`${submitClass} ${className}`}>
      {submitLabel}
    </button>
  );
  const open = (target: number) => {
    setIndex(target);
    setPane('prompt');
  };
  const write = () => {
    flushSync(() => setPane('write'));
    area.current?.focus();
  };
  const keepWriting = () => {
    const target = tasks.findIndex((entry) => entry.id === short[0]?.id);
    flushSync(() => {
      setAsking(false);
      if (target >= 0) setIndex(target);
      setPane('write');
    });
    area.current?.focus();
  };
  const picker = planned && tasks.length > 1;
  return (
    <div className="flex h-dvh min-h-[480px] flex-col gap-2.5 bg-site-paper pt-[max(env(safe-area-inset-top),0.75rem)] lg:gap-5 lg:px-7 lg:pt-4 lg:pb-7">
      <header className="flex items-center gap-2 px-3.5 lg:gap-3 lg:px-0">
        <button type="button" disabled={busy} onClick={() => setLeaving(true)} aria-label={t('exit')} className={`${BOX} w-12 lg:w-auto lg:px-4 ${FOCUS}`}>
          <XIcon size={20} />
          <span className="hidden lg:inline">{t('exit')}</span>
        </button>
        <h1 className="sr-only truncate font-display font-bold text-site-ink lg:not-sr-only lg:max-w-[22rem]">{title}</h1>
        <div ref={steps} className="flex min-w-0 flex-1 overflow-x-auto py-0.5">
          {planned ? (
            <ol aria-label={tExam('planLabel')} className="flex gap-2 lg:gap-3">
              {plan.map((slot, position) => (
                <li
                  key={slot.name}
                  aria-current={position === currentIndex ? 'step' : undefined}
                  className={`${CHIP} ${position === currentIndex ? 'bg-site-navy text-white' : slot.status === 'DONE' ? 'bg-pill-positive-bg text-pill-positive-ink' : 'bg-white text-site-muted'}`}
                >
                  {slot.status === 'DONE' ? <CheckIcon size={16} /> : null}
                  {slot.name}
                  <span className="sr-only">{` (${tExam(slot.status === 'DONE' ? 'sectionDone' : slot.status === 'CURRENT' ? 'sectionCurrent' : 'sectionUpcoming')})`}</span>
                </li>
              ))}
            </ol>
          ) : tasks.length > 1 ? (
            <nav aria-label={t('questionsLabel')} className="flex gap-2 lg:gap-3">
              {tasks.map((entry, position) => {
                const state = writingStatus(text(entry.id), entry.minWords);
                const current = position === index;
                const label = state === 'complete' ? (entry.minWords === null ? 'written' : 'enough') : state;
                return (
                  <button
                    key={entry.id}
                    type="button"
                    aria-current={current ? 'step' : undefined}
                    aria-label={t('chip', { title: entry.title, status: t(`status.${label}`) })}
                    onClick={() => open(position)}
                    className={`${CHIP} touch-manipulation whitespace-nowrap ${FOCUS} ${current ? 'bg-site-navy text-white' : state === 'complete' ? 'bg-pill-positive-bg text-pill-positive-ink' : 'bg-white text-site-muted'}`}
                  >
                    {state === 'complete' ? <CheckIcon size={16} /> : current ? <TypeIcon /> : null}
                    {entry.title}
                    <span className="hidden lg:inline">· {t(`status.${label}`)}</span>
                  </button>
                );
              })}
            </nav>
          ) : null}
        </div>
        {timer}
        <FullscreenButton />
        {submitButton('max-lg:hidden')}
      </header>
      {advancing ? (
        <p role="status" className="px-3.5 text-sm font-semibold text-site-text-2 lg:px-0">
          {tExam('sectionEnded')}
        </p>
      ) : null}
      <div className="px-3.5 lg:hidden">
        <PaneTabs pane={pane} onPane={setPane} panelId={id} count={tabCount(value, task.minWords)} />
      </div>
      <main className="flex min-h-0 flex-1 flex-col lg:grid lg:grid-cols-2 lg:grid-rows-[minmax(0,1fr)] lg:overflow-hidden lg:rounded-3xl lg:bg-white lg:shadow-[0_5px_0_var(--site-lift)]">
        <section id={`${id}-prompt`} aria-label={t('promptLabel')} className={`min-h-0 flex-1 flex-col lg:flex lg:border-r-2 lg:border-site-lift ${pane === 'prompt' ? 'flex' : 'hidden'}`}>
          {/* Vùng cuộn riêng phải tới được bằng bàn phím. */}
          <div tabIndex={0} className={`mx-3.5 mb-3 flex min-h-0 flex-1 flex-col gap-3 overflow-y-auto rounded-2xl bg-white p-4 lg:m-0 lg:rounded-none lg:p-8 ${FOCUS}`}>
            <h2 className="font-display text-sm font-bold text-site-navy">
              {task.title}
              {picker ? <span className="font-semibold text-site-muted">{` · ${t('position', { n: index + 1, total: tasks.length })}`}</span> : null}
            </h2>
            {ielts ? <p className="text-[15px] text-site-text-2">{t('suggested', { n: task.minWords === 150 ? 20 : 40 })}</p> : null}
            {sections.map((section, position) => (
              <div key={`material-${position}`} hidden={position !== task.section} className="flex flex-col gap-4">
                {(section.activities ?? []).filter((activity) => isMaterial(activity.type)).map((activity) => renderMaterial(activity, position === task.section))}
              </div>
            ))}
            <BlockView key={task.id} blocks={task.prompt} />
            {ielts && first && task.id !== first.id ? (
              <p className="mt-auto flex gap-2 rounded-2xl bg-site-cyan-soft p-3 text-sm text-site-ink">
                <span className="mt-0.5 shrink-0">
                  <InfoIcon />
                </span>
                {t('weight', { first: first.title, second: task.title })}
              </p>
            ) : null}
          </div>
          <div className="border-t-2 border-site-lift bg-white p-3.5 pb-[max(env(safe-area-inset-bottom),0.875rem)] lg:hidden">
            <button type="button" onClick={write} className={`${BTN_ORANGE} w-full`}>
              <TypeIcon />
              {t('writeNow')}
            </button>
          </div>
        </section>
        <section id={`${id}-write`} aria-label={t('answerLabel')} className={`min-h-0 flex-1 flex-col gap-3 lg:flex lg:overflow-y-auto lg:p-8 ${pane === 'write' ? 'flex' : 'hidden'}`}>
          <label htmlFor={`${id}-text`} className="sr-only">
            {t('answerLabel')}
          </label>
          <textarea
            id={`${id}-text`}
            ref={area}
            value={value}
            maxLength={6000}
            placeholder={t('placeholder')}
            aria-describedby={`${id}-task ${id}-count`}
            onChange={(event) => {
              const raw = event.target.value;
              // Nháp chỉ có khoảng trắng thì xoá; ô viết vẫn giữ đúng chữ em gõ nên ghi lại sau cùng.
              onChange(task.id, raw.trim() ? { text: raw } : null);
              essays.note(task.id, { text: raw });
            }}
            className="mx-3.5 min-h-32 flex-1 resize-none rounded-2xl border-2 border-site-lift bg-white px-4 py-3 text-base leading-relaxed text-site-text outline-none focus:border-site-navy lg:mx-0 lg:px-6 lg:py-4 lg:text-lg"
          />
          <span id={`${id}-task`} className="sr-only">
            {task.title}
          </span>
          <p role="status" className="sr-only">
            {task.minWords !== null && countWords(value) >= task.minWords ? t('enough') : ''}
          </p>
          <div className="flex flex-col gap-3 border-t-2 border-site-lift bg-white p-3.5 pb-[max(env(safe-area-inset-bottom),0.875rem)] lg:border-0 lg:p-0">
            <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
              <WordMeter id={`${id}-count`} text={value} minWords={task.minWords} maxWords={task.maxWords} />
              <p role="status" className={`flex items-center gap-1.5 text-sm font-semibold ${status === 'saved' && savedAt !== null ? 'text-pill-positive-ink' : 'text-site-muted'}`}>
                {status !== 'saved' ? (
                  tExam(`answerSave.${status}`)
                ) : savedAt !== null ? (
                  <>
                    <CheckIcon size={16} />
                    {t('savedAt', { time: format.dateTime(new Date(savedAt), { hour: '2-digit', minute: '2-digit' }) })}
                  </>
                ) : (
                  t('autosave')
                )}
              </p>
            </div>
            {error ? (
              <p role="alert" className="rounded-xl bg-pill-negative-bg p-3 text-[15px] text-pill-negative-ink">
                {error}
              </p>
            ) : null}
            {picker ? (
              <div>
                <p id={`${id}-pick`} className="mb-2 font-display text-sm font-bold text-site-navy">
                  {t('pick')}
                </p>
                <ol aria-labelledby={`${id}-pick`} className="flex gap-2 overflow-x-auto">
                  {tasks.map((entry, position) => {
                    const state = writingStatus(text(entry.id), entry.minWords);
                    const label = state === 'complete' ? (entry.minWords === null ? 'written' : 'enough') : state;
                    return (
                      <li key={entry.id} className="min-w-20 flex-1">
                        <button
                          type="button"
                          aria-current={position === index ? 'step' : undefined}
                          aria-label={t('chip', { title: entry.title, status: t(`status.${label}`) })}
                          onClick={() => setIndex(position)}
                          className={`flex h-14 w-full touch-manipulation flex-col items-center justify-center rounded-2xl border-2 font-display font-bold ${FOCUS} ${
                            position === index ? 'border-site-navy bg-site-navy text-white' : state === 'complete' ? 'border-pill-positive-bg bg-pill-positive-bg text-pill-positive-ink' : 'border-site-lift bg-white text-site-ink'
                          }`}
                        >
                          <span className="num text-lg leading-tight">{position + 1}</span>
                          <span className="text-xs">{t(`status.${label}`)}</span>
                        </button>
                      </li>
                    );
                  })}
                </ol>
              </div>
            ) : null}
            {next ? (
              <button type="button" onClick={() => open(index + 1)} className={`${BTN_ORANGE} w-full`}>
                {t('next', { title: next.title })}
                <ArrowRightIcon size={20} />
              </button>
            ) : null}
            {submitButton('w-full lg:hidden')}
          </div>
        </section>
      </main>
      {asking ? (
        <ShortfallDialog
          title={short.length > 0 ? shortfallTitle(short) : tExam('nextSectionTitle')}
          keepLabel={short.length > 0 ? t('dialog.keep') : tExam('stay')}
          confirmLabel={isLastSection ? t('dialog.submit') : short.length > 0 ? t('dialog.goNext') : tExam('goNext')}
          onKeep={short.length > 0 ? keepWriting : () => setAsking(false)}
          onConfirm={() => {
            setAsking(false);
            onSubmit();
          }}
        >
          {short.length > 0 ? <ShortfallText short={short} /> : null}
          <p>{t(isLastSection ? 'dialog.final' : 'dialog.locked')}</p>
          {short.length > 0 && seconds !== null && seconds > 0 ? <p className="num text-site-muted">{t.rich('dialog.time', { time: clockText(seconds), b: (chunk) => <b>{chunk}</b> })}</p> : null}
        </ShortfallDialog>
      ) : null}
      {leaving ? (
        <ConfirmDialog title={tExam('leaveTitle')} confirmLabel={tExam('leaveConfirm')} cancelLabel={tExam('keepGoing')} pending={false} onConfirm={onLeave} onCancel={() => setLeaving(false)}>
          <p>{tExam('leaveWarning')}</p>
        </ConfirmDialog>
      ) : null}
    </div>
  );
}

const subscribeFullscreen = (change: () => void) => {
  document.addEventListener('fullscreenchange', change);
  return () => document.removeEventListener('fullscreenchange', change);
};

/** Toàn màn hình, chỉ máy tính và chỉ khi trình duyệt cho (iPhone không có). */
function FullscreenButton() {
  const t = useTranslations('student.writingRoom');
  const supported = useSyncExternalStore(subscribeFullscreen, () => document.fullscreenEnabled, () => false);
  const full = useSyncExternalStore(subscribeFullscreen, () => document.fullscreenElement !== null, () => false);
  if (!supported) return null;
  return (
    <button
      type="button"
      aria-label={t(full ? 'exitFullscreen' : 'fullscreen')}
      aria-pressed={full}
      onClick={() => void (full ? document.exitFullscreen() : document.documentElement.requestFullscreen())}
      className={`${BOX} hidden w-12 lg:flex ${FOCUS}`}
    >
      <ExpandIcon />
    </button>
  );
}
