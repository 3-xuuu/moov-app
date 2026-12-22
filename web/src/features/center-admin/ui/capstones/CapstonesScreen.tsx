'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useState } from 'react';
import { JrViewer } from '@/features/showcase/JrViewer';
import { StageViewer } from '@/features/showcase/StageViewer';
import { RunnerView } from '@/features/workshop/RunnerView';
import type { Project } from '@/features/workshop/model';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Item = components['schemas']['CapstoneQueueItem'];
type Submitted = components['schemas']['CapstoneProject'];
type Page = components['schemas']['PageResponseCapstoneQueueItem'];
const STATUSES = ['PENDING', 'GRADED'] as const;
type Status = (typeof STATUSES)[number];
const CRITERIA = ['idea', 'technique', 'creativity', 'presentation'] as const;
const PAGE_SIZE = 10;
const KEY = ['admin', 'capstones'] as const;

/**
 * Chấm dự án tốt nghiệp (Nhóm 11, K5c; chưa có frame Figma): hàng chờ của trung tâm, hạn gần nhất trước, bài quá hạn có nhãn. Giáo viên đọc mô tả của em, mở ngay tại đây dự án đúng như lúc em nộp,
 * chấm bốn tiêu chí 1 đến 5 rồi duyệt (khi đủ điểm đạt) hoặc trả về sửa kèm nhận xét. Học sinh chỉ hiện biệt danh. Chấm lại thì ghi đè.
 */
export function CapstonesScreen() {
  const t = useTranslations('centerAdmin.capstones');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const [status, setStatus] = useState<Status>('PENDING');
  const [page, setPage] = useState(0);
  const list = useQuery({
    queryKey: [...KEY, status, page],
    queryFn: () => api.get<Page>('/api/admin/reports/capstones', { status, page, size: PAGE_SIZE }),
    staleTime: 0,
    placeholderData: (previous) => previous,
  });
  const total = list.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  // Chấm xong bài cuối của trang cuối thì trang đó rỗng: lùi về trang cuối còn bài, không hiện "trống" khi các trang trước còn bài.
  if (list.data && !list.isPlaceholderData && page >= pages) setPage(pages - 1);

  return (
    <>
      <div>
        <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
        <p className="mt-1 max-w-[720px] text-sm text-muted">{t('subtitle')}</p>
      </div>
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
            className={`-mb-px h-10 border-b-2 px-4 text-sm font-medium transition-colors focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-accent ${status === item ? 'border-accent text-ink' : 'border-transparent text-muted hover:text-ink'}`}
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
        ) : (list.data?.items ?? []).length === 0 ? (
          <p className="text-sm text-muted">{t(`empty.${status}`)}</p>
        ) : (
          <ul className="flex flex-col gap-4">
            {(list.data?.items ?? []).map((item) => (
              <CapstoneCard key={item.id} item={item} />
            ))}
          </ul>
        )}
      </div>
      {total > PAGE_SIZE ? (
        <nav aria-label={t('pages')} className="mt-4 flex items-center justify-between gap-3">
          <Button disabled={page === 0} onClick={() => setPage((p) => Math.max(0, p - 1))}>{t('previous')}</Button>
          <span className="num text-sm text-muted">{t('pageOf', { page: page + 1, pages })}</span>
          <Button disabled={page + 1 >= pages} onClick={() => setPage((p) => p + 1)}>{t('next')}</Button>
        </nav>
      ) : null}
    </>
  );
}

function CapstoneCard({ item }: { item: Item }) {
  const t = useTranslations('centerAdmin.capstones');
  const errorText = useErrorMessage();
  const format = useFormatter();
  const queryClient = useQueryClient();
  const [scores, setScores] = useState<Record<string, string>>(() => Object.fromEntries(CRITERIA.map((c) => [c, String(item.scores?.[c] ?? '')])));
  const [comment, setComment] = useState(item.comment ?? '');
  const [problem, setProblem] = useState<string | null>(null);
  const grade = useMutation({
    mutationFn: (body: { scores: Record<string, number>; comment: string; approve: boolean }) => api.put<Item>(`/api/admin/reports/capstones/${item.id}`, body),
    onSuccess: () => void queryClient.invalidateQueries({ queryKey: KEY }),
  });

  function submit(approve: boolean) {
    setProblem(null);
    const parsed: Record<string, number> = {};
    for (const c of CRITERIA) {
      const n = Number(scores[c]);
      if (!Number.isInteger(n) || n < 1 || n > 5) return setProblem(t('scoreInvalid'));
      parsed[c] = n;
    }
    if (!approve && comment.trim() === '') return setProblem(t('commentNeeded'));
    grade.mutate({ scores: parsed, comment: comment.trim(), approve });
  }

  const pending = item.status === 'SUBMITTED';
  const [viewing, setViewing] = useState(false);
  const scored = CRITERIA.every((c) => scores[c] !== '');
  const sum = CRITERIA.reduce((all, c) => all + Number(scores[c] || 0), 0);
  const passTotal = item.passTotal ?? 0;
  const tooLow = scored && sum < passTotal;
  return (
    <li className="rounded-[var(--radius-card)] border border-border bg-surface p-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <p className="text-sm text-muted">{item.courseTitle}</p>
          <p className="text-base font-semibold">{item.student ?? t('anonymous')} · {t(`type.${item.activityType as 'BLOCK_STAGE' | 'BLOCK_JR' | 'APP_BUILDER'}`)}</p>
          <p className="num text-xs text-muted">
            {t('submitted', { date: format.dateTime(new Date(item.submittedAt ?? 0), { dateStyle: 'medium', timeStyle: 'short' }), n: item.revision ?? 1 })}
            {pending ? ` · ${t('due', { date: format.dateTime(new Date(item.dueAt ?? 0), { dateStyle: 'medium' }) })}` : ''}
          </p>
        </div>
        <div className="flex items-center gap-2">
          {item.overdue ? <StatusPill tone="negative">{t('overdue')}</StatusPill> : null}
          {(item.similarCount ?? 0) > 0 ? <StatusPill tone="warning">{t('similar', { n: item.similarCount ?? 0 })}</StatusPill> : null}
          <StatusPill tone={item.status === 'APPROVED' ? 'positive' : item.status === 'REVISION' ? 'warning' : 'accent'}>{t(`state.${item.status as 'SUBMITTED' | 'APPROVED' | 'REVISION'}`)}</StatusPill>
        </div>
      </div>
      <p className="mt-3 rounded-[var(--radius-control)] bg-raised p-3 text-sm whitespace-pre-wrap">{item.description}</p>
      <div className="mt-3 flex flex-col items-start gap-3">
        <Button aria-expanded={viewing} onClick={() => setViewing(!viewing)}>{t(viewing ? 'hideProject' : 'openProject')}</Button>
        {viewing ? <SubmittedProject key={item.submittedAt} id={item.id ?? ''} stamp={item.submittedAt} /> : null}
      </div>
      <fieldset className="mt-4">
        <legend className="text-sm font-medium">{t('criteria')}</legend>
        <div className="mt-2 flex flex-wrap gap-x-5 gap-y-3">
          {CRITERIA.map((c) => (
            <label key={c} className="flex flex-col gap-1 text-sm">
              {t(`criterion.${c}`)}
              <select value={scores[c]} onChange={(e) => setScores({ ...scores, [c]: e.target.value })} className="num h-10 w-20 rounded-[var(--radius-control)] border border-control bg-surface px-2 text-base outline-none focus:border-accent">
                <option value="">–</option>
                {[1, 2, 3, 4, 5].map((n) => (
                  <option key={n} value={n}>{n}</option>
                ))}
              </select>
            </label>
          ))}
        </div>
      </fieldset>
      {scored ? <p role="status" className={`num mt-2 text-sm ${tooLow ? 'text-negative' : 'text-muted'}`}>{t('totalNeeded', { total: sum, pass: passTotal })}</p> : null}
      <label className="mt-3 block text-sm font-medium">
        {t('comment')}
        <textarea value={comment} onChange={(e) => setComment(e.target.value)} rows={3} maxLength={2000} className="mt-1 block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none focus:border-accent" />
      </label>
      {problem ? <p role="alert" className="mt-2 text-sm text-negative">{problem}</p> : null}
      {grade.isError ? <div className="mt-2"><Notice tone="error">{errorText(grade.error)}</Notice></div> : null}
      <div className="mt-3 flex flex-wrap gap-2">
        <Button variant="primary" pending={grade.isPending} disabled={tooLow} onClick={() => submit(true)}>{t('approve')}</Button>
        <Button pending={grade.isPending} onClick={() => submit(false)}>{t('revision')}</Button>
      </div>
    </li>
  );
}

/** Dự án đúng như lúc em nộp (bản giữ riêng), em sửa tiếp không làm bài đang chấm đổi theo. */
export function SubmittedProject({ id, stamp }: { id: string; stamp?: string }) {
  const t = useTranslations('centerAdmin.capstones');
  const base = `/api/admin/reports/capstones/${id}`;
  const project = useQuery({ queryKey: [...KEY, 'project', id, stamp], queryFn: () => api.get<Submitted>(`${base}/project`), staleTime: 0, retry: false });
  if (project.isPending) return <p className="text-sm text-muted">…</p>;
  if (project.isError) return <p role="alert" className="text-sm text-negative">{t('projectFailed')}</p>;
  const { activityType, snapshot, design, blocks } = project.data;
  return (
    <div className="flex w-full max-w-[640px] flex-col gap-2">
      {snapshot ? null : <p className="text-sm text-muted">{t('liveProject')}</p>}
      {activityType === 'BLOCK_JR' ? (
        <JrViewer fileUrl={`${base}/project-file`} />
      ) : activityType === 'BLOCK_STAGE' ? (
        <StageViewer fileUrl={`${base}/project-file`} />
      ) : (
        <div className="w-full max-w-sm">
          <RunnerView project={{ design, blocks } as Project} assets={[]} sensorsAllowed />
        </div>
      )}
    </div>
  );
}
