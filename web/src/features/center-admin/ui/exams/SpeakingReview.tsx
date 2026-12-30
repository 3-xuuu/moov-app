'use client';

import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useState } from 'react';
import { isRecord } from '@/features/activities/types';
import { api } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

/** Khớp record `ExamSpeakingService.SpeakingItem` của api. */
type SpeakingItem = {
  attemptId: string;
  activityId: string;
  lessonTitle: string | null;
  courseTitle: string | null;
  section: string | null;
  student: string | null;
  submittedAt: string;
  prompt: unknown;
  feedback: unknown;
  aiScore: number;
  score: number | null;
  comment: string | null;
};
type SpeakingPage = { items: SpeakingItem[]; page: number; size: number; total: number };
type Status = 'PENDING' | 'GRADED';

const SIZE = 10;
const KEY = ['admin', 'exam-speakings'] as const;
const SEGMENT = 'flex min-h-11 items-center gap-2 rounded-[6px] px-4 text-sm font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-accent';

/** Câu em đọc kèm điểm máy chấm từng câu (câu chưa đọc không có điểm). */
function sentencesOf(item: SpeakingItem) {
  const scores = new Map<string, number>();
  if (isRecord(item.feedback) && Array.isArray(item.feedback.items)) {
    item.feedback.items.filter(isRecord).forEach((entry) => {
      if (typeof entry.id === 'string' && typeof entry.score === 'number') scores.set(entry.id, entry.score);
    });
  }
  const list = isRecord(item.prompt) && Array.isArray(item.prompt.sentences) ? item.prompt.sentences.filter(isRecord) : [];
  return list.map((entry, index) => ({ id: String(entry.id ?? index), text: String(entry.text ?? ''), score: scores.get(String(entry.id)) ?? 0 }));
}

function SpeakingCard({ item, onSaved }: { item: SpeakingItem; onSaved: () => void }) {
  const t = useTranslations('centerAdmin.speakingReview');
  const tWritings = useTranslations('centerAdmin.writings');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const [score, setScore] = useState(String(item.score ?? item.aiScore));
  const [comment, setComment] = useState(item.comment ?? '');
  const value = Number(score);
  const valid = score.trim() !== '' && Number.isInteger(value) && value >= 0 && value <= 100;
  const save = useMutation({
    mutationFn: () => api.put<SpeakingItem>(`/api/admin/reports/exam-speakings/${item.attemptId}/${item.activityId}`, { score: value, comment: comment.trim() || null }),
    onSuccess: onSaved,
  });
  const name = item.student ?? tWritings('noNickname');
  const commentId = `speaking-comment-${item.attemptId}-${item.activityId}`;

  return (
    <li className="rounded-[var(--radius-card)] border border-border bg-surface p-4">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <div className="min-w-0">
          <h2 className="text-base font-semibold">{name}</h2>
          <p className="text-[13px] text-muted">{[item.courseTitle, item.lessonTitle ?? tWritings('unknownExam'), item.section].filter(Boolean).join(' · ')}</p>
        </div>
        <p className="num text-[13px] text-muted">{format.dateTime(new Date(item.submittedAt), { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' })}</p>
      </div>
      <ul className="mt-3 flex flex-col gap-1.5">
        {sentencesOf(item).map((sentence) => (
          <li key={sentence.id} className="flex items-start justify-between gap-3 rounded-[var(--radius-control)] bg-raised px-3 py-2 text-sm">
            <span className="min-w-0 break-words">{sentence.text}</span>
            <span className="num shrink-0 font-semibold">{t('sentenceScore', { score: Math.round(sentence.score) })}</span>
          </li>
        ))}
      </ul>
      <p className="mt-3">
        <StatusPill tone={item.score === null ? 'accent' : 'neutral'}>{t('aiScore', { score: item.aiScore })}</StatusPill>
      </p>
      <form
        className="mt-3 flex flex-col gap-3 sm:flex-row sm:items-end"
        onSubmit={(event) => {
          event.preventDefault();
          if (valid) save.mutate();
        }}
      >
        <TextField className="sm:w-44" label={t('score')} type="number" inputMode="numeric" min={0} max={100} value={score} onChange={(event) => setScore(event.target.value)} />
        <div className="min-w-0 flex-1">
          <label htmlFor={commentId} className="block text-sm font-medium">
            {t('comment')}
          </label>
          <textarea
            id={commentId}
            rows={2}
            maxLength={2000}
            value={comment}
            onChange={(event) => setComment(event.target.value)}
            className="mt-1 block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent"
          />
        </div>
        <Button type="submit" variant="primary" className="h-11" disabled={!valid} pending={save.isPending}>
          {t(item.score === null ? 'approve' : 'save')}
        </Button>
      </form>
      <div aria-live="polite" className="mt-2 empty:hidden">
        {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
      </div>
    </li>
  );
}

/** Duyệt điểm bài nói (đọc to) của đề thi: máy đã chấm lúc thi, thầy cô giữ nguyên hay sửa. Chờ duyệt cũ nhất trước. */
export function SpeakingReview() {
  const t = useTranslations('centerAdmin.speakingReview');
  const tWritings = useTranslations('centerAdmin.writings');
  const tCommon = useTranslations('common');
  const queryClient = useQueryClient();
  const [status, setStatus] = useState<Status>('PENDING');
  const [page, setPage] = useState(0);
  const [saved, setSaved] = useState(false);
  const list = useQuery({
    queryKey: [...KEY, status, page],
    queryFn: () => api.get<SpeakingPage>('/api/admin/reports/exam-speakings', { status, page, size: SIZE }),
    staleTime: 0,
    placeholderData: keepPreviousData,
  });
  const total = list.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / SIZE));
  // Duyệt hết trang cuối thì lùi về trang còn bài.
  if (page > 0 && page >= pages && !list.isPlaceholderData) setPage(pages - 1);

  return (
    <>
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
      <p className="mt-1 max-w-[720px] text-sm text-muted">{t('intro')}</p>
      <div role="group" aria-label={t('title')} className="mt-4 inline-flex gap-1 rounded-[var(--radius-control)] border border-control bg-surface p-0.5">
        {(['PENDING', 'GRADED'] as const).map((item) => (
          <button
            key={item}
            type="button"
            aria-pressed={status === item}
            onClick={() => {
              setStatus(item);
              setPage(0);
              setSaved(false);
            }}
            className={`${SEGMENT} ${status === item ? 'bg-primary text-white' : 'text-ink hover:bg-raised'}`}
          >
            {t(`status.${item}`)}
            {status === item && list.data ? <span className="num text-xs">{total}</span> : null}
          </button>
        ))}
      </div>
      <div aria-live="polite" className="empty:hidden">
        {saved ? (
          <div className="mt-4">
            <Notice tone="success">{t('saved')}</Notice>
          </div>
        ) : null}
      </div>
      <div className="mt-4">
        {list.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : !list.data ? (
          <LoadError error={list.error} onRetry={() => list.refetch()} />
        ) : list.data.items.length === 0 ? (
          <Notice tone="info">{t(status === 'PENDING' ? 'emptyPending' : 'emptyGraded')}</Notice>
        ) : (
          <ul className="flex flex-col gap-3">
            {list.data.items.map((item) => (
              <SpeakingCard
                key={`${item.attemptId}-${item.activityId}`}
                item={item}
                onSaved={() => {
                  setSaved(true);
                  void queryClient.invalidateQueries({ queryKey: KEY });
                }}
              />
            ))}
          </ul>
        )}
      </div>
      {total > SIZE ? (
        <nav aria-label={tWritings('pages')} className="mt-4 flex items-center justify-between gap-3">
          <Button className="h-11" disabled={page === 0} onClick={() => setPage(page - 1)}>
            {tWritings('previous')}
          </Button>
          <span className="num text-sm text-muted">{tWritings('pageOf', { page: page + 1, pages })}</span>
          <Button className="h-11" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>
            {tWritings('next')}
          </Button>
        </nav>
      ) : null}
    </>
  );
}
