'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { CheckIcon, ChevronRightIcon, ClipboardIcon, ClockIcon, PencilIcon } from './icons';
import { practiceHref, type PracticeItem, type PracticeType } from './practice';
import { BTN_ORANGE, CARD, FOCUS } from './styles';

const STATES = {
  NEW: { tone: 'bg-site-paper-2 text-site-muted', Icon: ClipboardIcon },
  DOING: { tone: 'bg-site-reward-soft text-site-orange-ink', Icon: PencilIcon },
  WAITING: { tone: 'bg-site-cyan-soft text-site-ink', Icon: ClockIcon },
  DONE: { tone: 'bg-pill-positive-bg text-pill-positive-ink', Icon: CheckIcon },
} as const;

const TASKS = [
  'EMAIL',
  'PICTURE_STORY',
  'ARTICLE',
  'STORY',
  'MOVERS_COMPLETE_SENTENCE',
  'MOVERS_ANSWER_QUESTION',
  'MOVERS_WRITE_SENTENCE',
  'IELTS_TASK_1',
  'IELTS_TASK_2',
  'TOEIC_W_PICTURE_SENTENCE',
  'TOEIC_W_WRITTEN_REQUEST',
  'TOEIC_W_OPINION_ESSAY',
] as const;

/**
 * Một đề ở trang chọn đề. Điện thoại là dòng gọn: cả dòng là nút mở (đề đang làm dở thì hiện nguyên nút "Làm tiếp"); máy tính là thẻ có nút. Trạng thái luôn có chữ và icon, không chỉ màu.
 */
export function PracticeCard({ item, type, number, primary }: { item: PracticeItem; type: PracticeType; number: number; primary: boolean }) {
  const t = useTranslations('student.practiceHub');
  const title = item.lessonTitle ?? '';
  const exam = item.lessonKind === 'EXAM';
  const state = item.state === 'DOING' || item.state === 'WAITING' || item.state === 'DONE' ? item.state : 'NEW';
  const { tone, Icon } = STATES[state];
  const href = practiceHref(item, type);
  // Bài đã nộp hay đã làm xong mở lại để xem: đề thi vào kết quả lần gần nhất, bài học vào trang xem lại.
  const seen = exam ? `${href}?result=last` : `${practiceHref(item)}/review?only=${type}`;
  const main =
    state === 'DOING'
      ? { href, label: t('action.resume', { n: number }) }
      : state === 'WAITING'
        ? { href: seen, label: t('action.waiting') }
        : state === 'DONE'
          ? { href: seen, label: t(exam ? 'action.result' : 'action.review') }
          : { href, label: t('action.start') };

  const meta = [
    item.courseTitle,
    item.variant === 'ACADEMIC' || item.variant === 'GENERAL' ? t(`variant.${item.variant}`) : null,
    exam && (item.sections ?? 0) > 1 ? t('sections', { n: item.sections ?? 0 }) : null,
    exam && item.timeLimitMinutes ? t('minutes', { n: item.timeLimitMinutes }) : null,
  ].filter(Boolean);
  const tasks = item.writingTasks ?? [];
  const taskName = (task: string) => {
    const known = TASKS.find((entry) => entry === task);
    return known ? t(`task.${known}`) : null;
  };
  const kinds = [...new Set(tasks.flatMap((task) => taskName(task) ?? []))].join(', ');
  const detail =
    type === 'SPEAKING'
      ? t('speakingProgress', { done: item.activitiesDone ?? 0, total: item.activities ?? 0 })
      : tasks.length > 0 && tasks.every((task) => task.startsWith('IELTS_TASK_'))
        ? kinds
        : [t('questions', { n: tasks.length || (item.activities ?? 0) }), kinds].filter(Boolean).join(': ');

  const best = item.best;
  const value = best?.value;
  const score =
    best && value !== undefined && value !== null
      ? best.kind === 'BAND'
        ? t('value.BAND', { value: value.toFixed(1) })
        : t(best.kind === 'RAW' ? 'value.RAW' : 'value.PERCENT', { value: String(value), max: String(best.max ?? 100) })
      : null;
  const doing = state === 'DOING';

  return (
    <li className={`relative flex flex-wrap items-center gap-3 p-3.5 md:flex-col md:items-stretch md:p-5 ${CARD} ${primary ? 'border-site-orange' : ''}`}>
      <div className="grid min-w-0 flex-1 grid-cols-[auto_minmax(0,1fr)] content-start gap-x-3 md:flex-none">
        <p className="row-span-2 grid size-13 shrink-0 place-content-center self-center rounded-2xl bg-site-paper-2 text-center font-display font-bold text-site-navy md:row-span-1">
          <span className="text-xs">{t(exam || item.system ? 'number' : 'lessonNumber')}</span>
          <span className="num text-lg leading-none">{number}</span>
        </p>
        <div className="min-w-0 self-center">
          <h2 className="font-display text-base leading-snug font-bold break-words text-site-ink md:text-lg">{title}</h2>
          <p className="num text-[13px] text-site-muted">{meta.join(' · ')}</p>
        </div>
        <div className="min-w-0 md:col-span-2 md:mt-1">
          <p className="num mt-0.5 text-sm text-site-text-2">{detail}</p>
          <div className="mt-2 flex flex-wrap items-center gap-x-3 gap-y-1">
            <p className={`inline-flex items-center gap-1.5 rounded-xl px-2.5 py-1 font-display text-[13px] font-bold ${tone}`}>
              <Icon size={14} />
              {t(state === 'DONE' && exam && type === 'WRITING' ? 'state.GRADED' : `state.${state}`)}
            </p>
            {score ? (
              <p className="num text-sm text-site-muted">
                {t('best')} <span className="font-display font-bold text-site-ink">{score}</span>
              </p>
            ) : null}
          </div>
        </div>
      </div>
      <div className={`flex flex-col gap-2 md:mt-auto md:w-full ${doing ? 'w-full' : ''}`}>
        <Link
          href={main.href}
          aria-label={t('actionFor', { action: main.label, title })}
          className={
            doing
              ? primary
                ? `${BTN_ORANGE} h-12 w-full text-base`
                : `flex h-12 items-center justify-center rounded-2xl border-2 border-site-lift bg-white px-4 font-display font-bold text-site-ink ${FOCUS}`
              : `flex size-11 items-center justify-center rounded-2xl text-site-navy max-md:after:absolute max-md:after:inset-0 md:h-12 md:w-full md:border-2 md:border-site-lift md:bg-white md:px-4 md:font-display md:font-bold md:text-site-ink ${FOCUS}`
          }
        >
          <span className={doing ? '' : 'sr-only md:not-sr-only'}>{main.label}</span>
          {doing ? null : <ChevronRightIcon className="md:hidden" />}
        </Link>
      </div>
      {state === 'DONE' ? (
        <Link href={href} aria-label={t('actionFor', { action: t('action.again'), title })} className={`relative flex min-h-11 w-full items-center justify-center rounded-xl font-display font-bold text-site-navy underline ${FOCUS}`}>
          {t('action.again')}
        </Link>
      ) : null}
    </li>
  );
}
