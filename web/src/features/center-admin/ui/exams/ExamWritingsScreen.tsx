'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { AiAgreementPanel } from './AiAgreementPanel';
import { GradingView, type Queue } from './GradingView';
import { PAGE_SIZE, QUEUE_KEY, SYSTEMS, fetchQueue, refOf, type Ref, type System, type WritingItem } from './grading';
import { WritingList } from './WritingList';

const SEGMENT = 'flex min-h-11 items-center gap-2 rounded-[6px] px-4 text-sm font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-accent';
const segment = (on: boolean) => `${SEGMENT} ${on ? 'bg-primary text-white' : 'text-ink hover:bg-raised'}`;

/**
 * Chấm bài viết của đề thi (B25, mockup 82): hàng chờ lọc theo trạng thái và hệ thi, rồi màn chấm theo tiêu chí. Bộ lọc, trang và bài đang chấm nằm trên URL nên tải lại hay bấm Back vẫn đúng chỗ.
 * Học sinh chỉ hiện bằng biệt danh.
 */
export function ExamWritingsScreen() {
  const t = useTranslations('centerAdmin.writings');
  const tDesk = useTranslations('centerAdmin.writingDesk');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const status = params.get('status') === 'GRADED' ? 'GRADED' : 'PENDING';
  const system = SYSTEMS.find((item) => item === params.get('system')) ?? null;
  const page = Math.max(0, Number(params.get('page') ?? 1) - 1) || 0;
  const attemptId = params.get('attempt');
  const activityId = params.get('activity');

  const list = useQuery({
    queryKey: [...QUEUE_KEY, 'queue', status, system, page],
    queryFn: () => fetchQueue(status, system, page),
    staleTime: 0,
    placeholderData: (previous) => previous,
  });
  const ai = useQuery({ queryKey: ['admin', 'exam-writing-draft', 'status'], queryFn: () => api.get<components['schemas']['WritingDraftStatus']>('/api/admin/ai/exam-writings/status') });
  const aiOn = ai.data?.enabled === true;
  const [agreement, setAgreement] = useState(false);
  // Hàng bài lúc mở màn chấm: lưu điểm xong bài rời khỏi hàng chờ nhưng nút trước, sau vẫn đi đúng thứ tự cũ.
  const [snapshot, setSnapshot] = useState<Queue | null>(null);
  const [done, setDone] = useState(false);
  const oldest = useMutation({
    mutationFn: () => queryClient.fetchQuery({ queryKey: [...QUEUE_KEY, 'queue', 'PENDING', system, 0], queryFn: () => fetchQueue('PENDING', system, 0), staleTime: 0 }),
    onSuccess: (queue) => {
      const first = queue.items?.[0];
      if (!first) return;
      setDone(false);
      setSnapshot(null);
      go({ status: 'PENDING', page: 0, ref: refOf(first) }, 'push');
    },
  });
  // Bấm "Chấm lần lượt" mà không còn bài nào chờ.
  const nothingWaiting = oldest.isSuccess && !oldest.data.items?.length;

  function go(next: { status?: string; system?: System | null; page?: number; ref?: Ref | null }, how: 'push' | 'replace' = 'replace') {
    oldest.reset();
    const query = new URLSearchParams();
    const nextStatus = next.status ?? status;
    const nextSystem = next.system === undefined ? system : next.system;
    const nextPage = next.page ?? page;
    if (nextStatus !== 'PENDING') query.set('status', nextStatus);
    if (nextSystem) query.set('system', nextSystem);
    if (nextPage > 0) query.set('page', String(nextPage + 1));
    if (next.ref) {
      query.set('attempt', next.ref.attemptId);
      query.set('activity', next.ref.activityId);
    }
    router[how](query.size > 0 ? `${pathname}?${query.toString()}` : pathname, { scroll: false });
  }

  const items = list.data?.items ?? [];
  const current: Queue = { refs: items.map(refOf), offset: page * PAGE_SIZE, total: list.data?.total ?? 0 };

  function open(item: WritingItem) {
    setDone(false);
    setSnapshot(current);
    go({ ref: refOf(item) }, 'push');
  }

  if (attemptId && activityId) {
    return (
      <GradingView
        attemptId={attemptId}
        activityId={activityId}
        system={system}
        aiOn={aiOn}
        queue={snapshot ?? current}
        onOpen={(ref) => go({ ref })}
        onBack={() => go({ ref: null }, 'push')}
        onAllDone={() => {
          setDone(true);
          go({ status: 'PENDING', page: 0, ref: null });
        }}
      />
    );
  }

  const counts = list.data?.systemCounts ?? {};
  const chips = SYSTEMS.filter((item) => (counts[item] ?? 0) > 0 || item === system);
  const total = list.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  return (
    <>
      <div className="flex flex-wrap items-start gap-3">
        <div className="min-w-0 flex-1 basis-72">
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
          <p className="mt-1 max-w-[720px] text-sm text-muted">{t('subtitle')}</p>
        </div>
        {aiOn ? (
          <Button className="h-11" aria-expanded={agreement} onClick={() => setAgreement((open) => !open)}>
            {t('ai.agreement.open')}
          </Button>
        ) : null}
        <Button variant="primary" className="h-11" pending={oldest.isPending} onClick={() => oldest.mutate()}>
          {tDesk('startOldest')}
        </Button>
      </div>
      {agreement && aiOn ? <AiAgreementPanel /> : null}
      <div aria-live="polite" className="empty:hidden">
        {done ? (
          <div className="mt-4">
            <Notice tone="success">{tDesk('allDone')}</Notice>
          </div>
        ) : null}
        {nothingWaiting || oldest.isError ? (
          <div className="mt-4">
            <Notice tone={oldest.isError ? 'error' : 'info'}>{oldest.isError ? errorText(oldest.error) : t('emptyPending')}</Notice>
          </div>
        ) : null}
      </div>
      <div className="mt-5 flex flex-wrap items-center justify-between gap-3">
        <div role="group" aria-label={tDesk('systemFilter')} className="flex flex-wrap gap-1 rounded-[var(--radius-control)] border border-control bg-surface p-0.5">
          <button type="button" aria-pressed={system === null} onClick={() => go({ system: null, page: 0 })} className={segment(system === null)}>
            {tDesk('all')} <span className="num text-xs">{list.data?.allCount ?? 0}</span>
          </button>
          {chips.map((item) => (
            <button key={item} type="button" aria-pressed={system === item} onClick={() => go({ system: item, page: 0 })} className={segment(system === item)}>
              {tDesk(`system.${item}`)} <span className="num text-xs">{counts[item] ?? 0}</span>
            </button>
          ))}
        </div>
        <div role="tablist" aria-label={t('title')} className="flex gap-1 rounded-[var(--radius-control)] border border-control bg-surface p-0.5">
          {(['PENDING', 'GRADED'] as const).map((item) => (
            <button key={item} type="button" role="tab" aria-selected={status === item} onClick={() => go({ status: item, page: 0 })} className={segment(status === item)}>
              {t(`status.${item}`)}
              {status === item && list.data ? <span className="num text-xs">{list.data.allCount}</span> : null}
            </button>
          ))}
        </div>
      </div>
      <div className="mt-4" role="tabpanel">
        {list.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : list.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(list.error)}</Notice>
            <Button onClick={() => list.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : items.length === 0 ? (
          nothingWaiting && status === 'PENDING' ? null : <Notice tone="info">{t(status === 'PENDING' ? 'emptyPending' : 'emptyGraded')}</Notice>
        ) : (
          <>
            <WritingList items={items} label={t(`status.${status}`)} showDraft={aiOn} onOpen={open} />
            <p className="mt-2 flex flex-wrap justify-between gap-2 text-[13px] text-muted">
              <span className="hidden lg:inline">{tDesk('list.keys')}</span>
              <span className="ml-auto">{tDesk(status === 'PENDING' ? 'list.oldestFirst' : 'list.newestFirst')}</span>
            </p>
          </>
        )}
      </div>
      {total > PAGE_SIZE ? (
        <nav aria-label={t('pages')} className="mt-4 flex items-center justify-between gap-3">
          <Button className="h-11" disabled={page === 0} onClick={() => go({ page: page - 1 })}>
            {t('previous')}
          </Button>
          <span className="num text-sm text-muted">{t('pageOf', { page: page + 1, pages })}</span>
          <Button className="h-11" disabled={page + 1 >= pages} onClick={() => go({ page: page + 1 })}>
            {t('next')}
          </Button>
        </nav>
      ) : null}
    </>
  );
}
