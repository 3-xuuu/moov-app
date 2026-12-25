'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { useRef, type KeyboardEvent } from 'react';
import { Button } from '@/shared/ui/Button';
import { StatusPill } from '@/shared/ui/StatusPill';
import type { WritingItem } from './grading';

const COLUMNS = 'lg:grid-cols-[minmax(0,1.3fr)_minmax(0,1.6fr)_minmax(0,1fr)_8.5rem_7.5rem_7rem] lg:items-center lg:gap-4';

/** Bảng hàng chờ chấm (mockup 82-00): máy tính là các cột, điện thoại là thẻ xếp dọc. Mũi tên lên, xuống chuyển giữa các nút chấm. */
export function WritingList({ items, label, showDraft, onOpen }: { items: WritingItem[]; label: string; showDraft: boolean; onOpen: (item: WritingItem) => void }) {
  const t = useTranslations('centerAdmin.writingDesk');
  const tWritings = useTranslations('centerAdmin.writings');
  const tTask = useTranslations('centerAdmin.writings.ai.taskType');
  const format = useFormatter();
  const list = useRef<HTMLUListElement>(null);

  function move(event: KeyboardEvent<HTMLUListElement>) {
    const step = event.key === 'ArrowDown' ? 1 : event.key === 'ArrowUp' ? -1 : 0;
    if (step === 0) return;
    const buttons = Array.from(list.current?.querySelectorAll('button') ?? []);
    const next = buttons[buttons.indexOf(event.target as HTMLButtonElement) + step];
    if (!next) return;
    event.preventDefault();
    next.focus();
  }

  return (
    <div className="overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface">
      <div aria-hidden="true" className={`hidden bg-raised px-4 py-3 text-xs font-semibold text-muted lg:grid ${COLUMNS}`}>
        <span>{t('list.student')}</span>
        <span>{t('list.exam')}</span>
        <span>{t('list.words')}</span>
        <span>{t('list.submitted')}</span>
        <span>{showDraft ? t('list.draft') : ''}</span>
        <span />
      </div>
      <ul ref={list} aria-label={label} onKeyDown={move}>
        {items.map((item) => {
          const words = item.wordCount ?? 0;
          const short = item.minWords != null ? item.minWords - words : 0;
          const known = item.taskType && tTask.has(item.taskType) ? tTask(item.taskType) : null;
          const name = item.student ?? tWritings('noNickname');
          return (
            <li key={`${item.attemptId}-${item.activityId}`} className={`grid gap-2 border-t border-rule px-4 py-3 text-sm first:border-t-0 focus-within:bg-accent-soft/50 ${COLUMNS}`}>
              <div className="min-w-0">
                <p className="truncate text-[15px] font-semibold">{name}</p>
                <p className="truncate text-[13px] text-muted">{item.courseTitle}</p>
              </div>
              <div className="min-w-0">
                <p className="truncate font-semibold">{item.lessonTitle ?? tWritings('unknownExam')}</p>
                <p className="truncate text-[13px] text-muted">{[item.section, known].filter(Boolean).join(' · ')}</p>
              </div>
              <div>
                <p className="num font-semibold">{item.minWords != null ? t('list.wordsOf', { n: words, min: item.minWords }) : t('list.wordCount', { n: words })}</p>
                {item.minWords != null ? (
                  <p className={`text-[13px] ${short > 0 ? 'font-semibold text-negative' : 'text-muted'}`}>{short > 0 ? t('list.short', { n: short }) : t('list.enough')}</p>
                ) : null}
              </div>
              <p className="num text-muted lg:text-ink">
                <span className="lg:sr-only">{t('list.submitted')}: </span>
                {item.submittedAt ? format.dateTime(new Date(item.submittedAt), { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' }) : ''}
              </p>
              <div>
                {showDraft ? <StatusPill tone={item.hasDraft ? 'accent' : 'neutral'}>{item.hasDraft ? t('list.hasDraft') : t('list.noDraft')}</StatusPill> : null}
              </div>
              <div className="flex items-center gap-2 lg:justify-end">
                <Button className="h-11 w-full lg:w-auto lg:min-w-24" aria-label={t(item.status === 'GRADED' ? 'list.reviewLabel' : 'list.gradeLabel', { name, exam: item.lessonTitle ?? '' })} onClick={() => onOpen(item)}>
                  {t(item.status === 'GRADED' ? 'list.review' : 'list.grade')}
                </Button>
              </div>
            </li>
          );
        })}
      </ul>
    </div>
  );
}
