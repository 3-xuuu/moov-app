'use client';

import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useEffect, useRef, useState } from 'react';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { useWritingDraft } from './AiDraftPanel';
import { GradeForm } from './GradeForm';
import { QUEUE_KEY, fetchAttempt, fetchQueue, refOf, sum, type QueuePage, type Ref, type System, type WritingItem } from './grading';
import { WritingPane } from './WritingPane';

/** Các bài của trang hàng chờ đang mở, để đi tới bài trước, bài sau. */
export type Queue = { refs: Ref[]; offset: number; total: number };

type Props = {
  attemptId: string;
  activityId: string;
  system: System | null;
  aiOn: boolean;
  queue: Queue;
  onOpen: (ref: Ref) => void;
  onBack: () => void;
  /** Vừa lưu xong và không còn bài nào chờ chấm. */
  onAllDone: () => void;
};

const same = (a: Ref, b: Ref) => a.attemptId === b.attemptId && a.activityId === b.activityId;

/** Màn chấm một bài (mockup 82-01 đến 05): đầu màn có các bài cùng lần thi và nút bài trước, bài sau; đề và bài làm bên trái, phiếu chấm bên phải. */
export function GradingView({ attemptId, activityId, system, aiOn, queue, onOpen, onBack, onAllDone }: Props) {
  const t = useTranslations('centerAdmin.writingDesk');
  const tWritings = useTranslations('centerAdmin.writings');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const queryClient = useQueryClient();
  const attemptKey = [...QUEUE_KEY, 'attempt', attemptId];
  const attempt = useQuery({ queryKey: attemptKey, queryFn: () => fetchAttempt(attemptId), staleTime: 0, refetchOnWindowFocus: false });
  const here = { attemptId, activityId };
  const draft = useWritingDraft(here, aiOn);
  const [notice, setNotice] = useState<string | null>(null);
  // Điểm đã lưu nhưng không tải được bài kế tiếp.
  const [nextError, setNextError] = useState<unknown>(null);
  const dirty = useRef(false);
  const heading = useRef<HTMLHeadingElement>(null);

  const siblings = attempt.data?.items ?? [];
  const item = siblings.find((s) => s.activityId === activityId);
  const loaded = item !== undefined;

  useEffect(() => {
    if (loaded) heading.current?.focus();
  }, [loaded, activityId]);

  useEffect(() => {
    const warn = (event: BeforeUnloadEvent) => {
      if (dirty.current) event.preventDefault();
    };
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, []);

  /** Rời bài đang chấm dở thì hỏi: điểm chưa lưu sẽ mất. */
  function leave(action: () => void) {
    if (dirty.current && !window.confirm(t('discard'))) return;
    dirty.current = false;
    setNotice(null);
    setNextError(null);
    action();
  }

  const back = (
    <Button className="h-11" onClick={() => leave(onBack)}>
      <span aria-hidden="true">←</span> {t('back')}
    </Button>
  );
  if (!item) {
    return (
      <div className="flex flex-col items-start gap-3">
        {back}
        {attempt.isPending ? <p className="text-sm text-muted">{tCommon('loading')}</p> : (
        attempt.isError ? <LoadError error={attempt.error} onRetry={() => attempt.refetch()} /> : <Notice tone="error">{t('notFound')}</Notice>
      )}
      </div>
    );
  }

  /** Nhãn của một bài trong lần thi: Task của IELTS; đề TOEIC đủ 8 câu thì "Câu n"; còn lại đánh số theo thứ tự các bài em đã làm (api không trả số câu trong đề). */
  function labelOf(other: WritingItem): string {
    if (other.taskType === 'IELTS_TASK_1') return 'Task 1';
    if (other.taskType === 'IELTS_TASK_2') return 'Task 2';
    const n = siblings.findIndex((s) => s.activityId === other.activityId) + 1;
    return t(other.system === 'TOEIC' && siblings.length === 8 ? 'question' : 'piece', { n });
  }

  function savedScore(other: WritingItem): string {
    if (other.score == null) return '';
    if (other.scoreScale === 'IELTS_BAND') return format.number(other.score, { minimumFractionDigits: 1 });
    if (other.grades && other.criteria) return `${sum(Object.values(other.grades))}/${sum(other.criteria.map((c) => c.max ?? 0))}`;
    return format.number(other.score);
  }

  const index = siblings.findIndex((s) => s.activityId === activityId);
  const nextSibling = [...siblings.slice(index + 1), ...siblings.slice(0, index)].find((s) => s.status !== 'GRADED');
  const position = queue.refs.findIndex((ref) => same(ref, here));
  const inQueue = position >= 0 ? position : queue.refs.findIndex((ref) => ref.attemptId === attemptId);

  async function saved(result: WritingItem, next: boolean) {
    queryClient.setQueryData<QueuePage>(attemptKey, (old) => (old ? { ...old, items: (old.items ?? []).map((s) => (s.activityId === result.activityId ? result : s)) } : old));
    void queryClient.invalidateQueries({ queryKey: QUEUE_KEY });
    setNotice(t('saved', { name: labelOf(result), score: savedScore(result) }));
    setNextError(null);
    if (!next) return;
    if (nextSibling) {
      onOpen(refOf(nextSibling));
      return;
    }
    try {
      const pending = await queryClient.fetchQuery({ queryKey: [...QUEUE_KEY, 'next', system], queryFn: () => fetchQueue('PENDING', system, 0, 2), staleTime: 0 });
      const first = (pending.items ?? []).find((s) => !same(refOf(s), here));
      if (first) onOpen(refOf(first));
      else onAllDone();
    } catch (error) {
      setNextError(error);
    }
  }

  const nextLabel = nextSibling ? t('saveNextSibling', { name: labelOf(nextSibling) }) : t('saveNext');
  const step = (delta: number) => {
    const ref = queue.refs[inQueue + delta];
    if (ref) leave(() => onOpen(ref));
  };

  return (
    <div>
      <div className="flex flex-wrap items-center gap-3">
        {back}
        <div className="min-w-0 flex-1 basis-56">
          <h1 ref={heading} tabIndex={-1} className="truncate text-lg font-bold outline-none">
            {item.student ?? tWritings('noNickname')}
          </h1>
          <p className="truncate text-[13px] text-muted">
            {[item.courseTitle, item.lessonTitle ?? tWritings('unknownExam'), item.submittedAt ? t('submittedAt', { at: format.dateTime(new Date(item.submittedAt), { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' }) }) : null]
              .filter(Boolean)
              .join(' · ')}
          </p>
        </div>
        {inQueue >= 0 ? (
          <div className="flex items-center gap-2">
            <Button className="size-11 px-0" aria-label={t('previous')} disabled={inQueue === 0} onClick={() => step(-1)}>
              <span aria-hidden="true">‹</span>
            </Button>
            <span className="num text-sm">{t('position', { n: queue.offset + inQueue + 1, total: Math.max(queue.total, queue.offset + queue.refs.length) })}</span>
            <Button className="size-11 px-0" aria-label={t('next')} disabled={inQueue >= queue.refs.length - 1} onClick={() => step(1)}>
              <span aria-hidden="true">›</span>
            </Button>
          </div>
        ) : null}
      </div>

      {siblings.length > 1 ? (
        <nav aria-label={t('siblings')} className="mt-3">
          <ul className="flex flex-wrap gap-1.5">
            {siblings.map((other) => {
              const current = other.activityId === activityId;
              return (
                <li key={other.activityId} className="min-w-28 flex-1 sm:max-w-44">
                  <button
                    type="button"
                    aria-current={current ? 'true' : undefined}
                    onClick={() => (current ? undefined : leave(() => onOpen(refOf(other))))}
                    className={`flex min-h-12 w-full flex-col items-center justify-center rounded-[var(--radius-control)] border px-2 py-1 text-[13px] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${current ? 'border-2 border-primary bg-accent-soft font-semibold' : 'border-control bg-surface hover:bg-raised'}`}
                  >
                    <span>
                      {labelOf(other)} · {t(current ? 'state.current' : other.status === 'GRADED' ? 'state.graded' : 'state.pending')}
                    </span>
                    {other.score != null ? <span className="num text-[15px] font-bold">{savedScore(other)}</span> : null}
                  </button>
                </li>
              );
            })}
          </ul>
        </nav>
      ) : null}

      <div aria-live="polite" className="empty:hidden">
        {notice ? <p className="mt-3 rounded-[var(--radius-control)] bg-pill-positive-bg px-4 py-2 text-sm font-medium text-pill-positive-ink">{notice}</p> : null}
        {nextError ? (
          <div className="mt-2">
            <ErrorNotice error={nextError} />
          </div>
        ) : null}
      </div>

      <div className="mt-3 grid items-start gap-4 lg:grid-cols-2 xl:grid-cols-[minmax(0,1fr)_33rem]">
        <WritingPane item={item} label={[item.section, labelOf(item)].filter(Boolean).join(' · ')} grade={draft.data?.draft?.grade} />
        <GradeForm
          key={`${attemptId}/${activityId}`}
          item={item}
          siblings={siblings}
          draft={draft}
          aiOn={aiOn}
          nextLabel={nextLabel}
          onDirty={(value) => {
            dirty.current = value;
          }}
          onSaved={(result, next) => void saved(result, next)}
        />
      </div>
    </div>
  );
}
