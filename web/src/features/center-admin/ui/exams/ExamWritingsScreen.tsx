'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useId, useState } from 'react';
import { BlockView } from '@/features/activities/BlockView';
import { isRecord, parseActivity, type Block } from '@/features/activities/types';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { AiAgreementPanel } from './AiAgreementPanel';
import { AiDraftPanel } from './AiDraftPanel';

type Item = components['schemas']['WritingItem'];
type Page = components['schemas']['PageResponseWritingItem'];
const STATUSES = ['PENDING', 'GRADED'] as const;
type Status = (typeof STATUSES)[number];
const PAGE_SIZE = 10;
const KEY = ['admin', 'exam-writings'] as const;

/** Đề bài của bài viết (khối chữ, ảnh, audio, đã bỏ đáp án): đọc bằng type guard của `parseActivity`; sai hình dạng thì không hiện đề (vẫn chấm được). */
function promptBlocks(prompt: unknown): Block[] {
  if (!isRecord(prompt)) return [];
  const parsed = parseActivity('WRITING', prompt);
  return parsed && parsed.type === 'WRITING' ? parsed.prompt : [];
}

/**
 * Chấm bài viết của đề thi (B25, A12; chưa có frame Figma): các bài viết học sinh đã nộp trong đề thi, chờ chấm hay đã chấm. Giáo viên đọc đề bài cạnh bài làm, nhập điểm
 * theo thang của đề (IELTS band 0 đến 9 bước 0,5; TOEIC Writing 0 đến 200 bội của 10; đề không có thang: 0 đến 100) và nhận xét. Học sinh chỉ thấy biệt danh. Chấm xong học sinh
 * thấy điểm và nhận xét, điểm tổng của đề tính lại. Chấm lại thì ghi đè.
 */
export function ExamWritingsScreen() {
  const t = useTranslations('centerAdmin.writings');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const [status, setStatus] = useState<Status>('PENDING');
  const [page, setPage] = useState(0);
  const list = useQuery({
    queryKey: [...KEY, status, page],
    queryFn: () => api.get<Page>('/api/admin/reports/exam-writings', { status, page, size: PAGE_SIZE }),
    staleTime: 0,
    placeholderData: (previous) => previous,
  });
  const ai = useQuery({ queryKey: ['admin', 'exam-writing-draft', 'status'], queryFn: () => api.get<components['schemas']['WritingDraftStatus']>('/api/admin/ai/exam-writings/status') });
  const total = list.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  return (
    <>
      <div>
        <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
        <p className="mt-1 max-w-[720px] text-sm text-muted">{t('subtitle')}</p>
      </div>
      {ai.data?.enabled === true ? <AiAgreementPanel /> : null}
      <div role="tablist" aria-label={t('title')} className="mt-5 flex gap-1 border-b border-border">
        {STATUSES.map((item) => (
          <button
            key={item}
            type="button"
            role="tab"
            aria-selected={status === item}
            onClick={() => {
              setStatus(item);
              setPage(0);
            }}
            className={`-mb-px h-10 border-b-2 px-4 text-sm font-medium transition-colors focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-accent ${status === item ? 'border-primary text-ink' : 'border-transparent text-muted hover:text-ink'}`}
          >
            {t(`status.${item}`)}
          </button>
        ))}
      </div>
      <div className="mt-5" role="tabpanel">
        {list.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : list.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(list.error)}</Notice>
            <Button onClick={() => list.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : (list.data.items ?? []).length === 0 ? (
          <Notice tone="info">{t(status === 'PENDING' ? 'emptyPending' : 'emptyGraded')}</Notice>
        ) : (
          <ul aria-label={t(`status.${status}`)} className="flex flex-col gap-4">
            {(list.data.items ?? []).map((item) => (
              <WritingCard key={`${item.attemptId}-${item.activityId}`} item={item} aiOn={ai.data?.enabled === true} />
            ))}
          </ul>
        )}
      </div>
      {total > PAGE_SIZE ? (
        <nav aria-label={t('pages')} className="mt-4 flex items-center justify-between gap-3">
          <Button disabled={page === 0} onClick={() => setPage((p) => Math.max(0, p - 1))}>
            {t('previous')}
          </Button>
          <span className="num text-sm text-muted">{t('pageOf', { page: page + 1, pages })}</span>
          <Button disabled={page + 1 >= pages} onClick={() => setPage((p) => p + 1)}>
            {t('next')}
          </Button>
        </nav>
      ) : null}
    </>
  );
}

function WritingCard({ item, aiOn }: { item: Item; aiOn: boolean }) {
  const t = useTranslations('centerAdmin.writings');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const id = useId();
  const [score, setScore] = useState(item.score === undefined || item.score === null ? '' : String(item.score));
  const [comment, setComment] = useState(item.comment ?? '');
  const [invalid, setInvalid] = useState(false);
  const scale = item.scoreScale ?? 'NONE';
  const save = useMutation({
    mutationFn: (body: { score: number; comment: string }) => api.put<Item>(`/api/admin/reports/exam-writings/${item.attemptId}/${item.activityId}`, body),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: KEY });
    },
  });

  function submit() {
    const value = Number(score.trim().replace(',', '.'));
    const ok = score.trim() !== '' && Number.isFinite(value) && (scale === 'IELTS_BAND' ? value >= 0 && value <= 9 && value * 2 === Math.round(value * 2) : scale === 'TOEIC_SCALED' ? value >= 0 && value <= 200 && value % 10 === 0 : value >= 0 && value <= 100 && Number.isInteger(value));
    setInvalid(!ok);
    if (ok) save.mutate({ score: value, comment: comment.trim() });
  }

  return (
    <li className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-base font-semibold">
          {item.lessonTitle ?? t('unknownExam')}
          {item.section ? <span className="font-normal text-muted"> · {item.section}</span> : null}
        </h2>
        <StatusPill tone={item.status === 'GRADED' ? 'positive' : 'warning'}>{t(`status.${item.status === 'GRADED' ? 'GRADED' : 'PENDING'}`)}</StatusPill>
      </div>
      <p className="mt-0.5 text-[13px] text-muted">
        {item.student ?? t('noNickname')} · {item.submittedAt ? format.dateTime(new Date(item.submittedAt), { dateStyle: 'medium', timeStyle: 'short' }) : ''}
      </p>
      <div className="mt-4 grid gap-4 lg:grid-cols-2">
        <section aria-label={t('prompt')} className="rounded-md bg-raised/60 p-3">
          <h3 className="mb-2 text-xs font-semibold text-muted uppercase">{t('prompt')}</h3>
          <BlockView blocks={promptBlocks(item.prompt)} />
        </section>
        <section aria-label={t('answer')} className="rounded-md border border-border p-3">
          <h3 className="mb-2 text-xs font-semibold text-muted uppercase">{t('answer')}</h3>
          <p className="text-[15px] whitespace-pre-wrap">{item.text ?? ''}</p>
          <p className="num mt-2 text-xs text-muted">{t('words', { n: (item.text ?? '').trim().split(/\s+/).filter(Boolean).length })}</p>
        </section>
      </div>
      {aiOn && item.attemptId && item.activityId ? (
        <AiDraftPanel
          attemptId={item.attemptId}
          activityId={item.activityId}
          onUse={
            scale === 'NONE'
              ? (value, note) => {
                  setScore(String(value));
                  setComment((current) => current || note);
                  setInvalid(false);
                }
              : null
          }
        />
      ) : null}
      <div className="mt-4 grid gap-3 sm:grid-cols-[160px_minmax(0,1fr)]">
        <TextField
          label={t('score', { scale: t(`scale.${scale}`) })}
          hint={t(`scaleHint.${scale}`)}
          inputMode="decimal"
          value={score}
          maxLength={5}
          error={invalid ? t('scoreInvalid') : undefined}
          onChange={(event) => setScore(event.target.value)}
        />
        <div>
          <label htmlFor={`${id}-comment`} className="mb-2 block text-sm font-medium">
            {t('comment')}
          </label>
          <textarea
            id={`${id}-comment`}
            rows={3}
            maxLength={2000}
            value={comment}
            onChange={(event) => setComment(event.target.value)}
            className="block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
          />
        </div>
      </div>
      {save.isError ? <div className="mt-3"><Notice tone="error">{errorText(save.error)}</Notice></div> : null}
      <div className="mt-3">
        <Button variant="primary" pending={save.isPending} onClick={submit}>
          {item.status === 'GRADED' ? t('regrade') : t('grade')}
        </Button>
      </div>
    </li>
  );
}
