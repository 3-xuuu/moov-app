'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { useState, type ReactNode } from 'react';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { LoadError } from '@/shared/ui/LoadError';
import { StatusPill } from '@/shared/ui/StatusPill';
import { COMPOSE_MESSAGES, LIST_SIZE, isSending, useSentList, useWithdraw, type ComposeArea } from '../api';

type Row = { id?: string; title?: string; status?: string; recipients?: number; createdAt?: string };

const TONES = { PENDING: 'accent', SENDING: 'accent', SENT: 'positive', WITHDRAWN: 'neutral', FAILED: 'negative' } as const;

/**
 * Các bản đã gửi, mới nhất trước: trạng thái, số người đã tới, nút Thu hồi. Tự hỏi lại khi còn bản đang gửi.
 *
 * @param children nội dung một dòng (đối tượng và chữ đã gửi)
 * @param canWithdraw bản người đang xem được thu hồi
 */
export function SentList<T extends Row>({
  area,
  page,
  onPage,
  canWithdraw,
  onWithdrawn,
  children,
}: {
  area: ComposeArea;
  page: number;
  onPage: (page: number) => void;
  canWithdraw: (item: T) => boolean;
  onWithdrawn: () => void;
  children: (item: T) => ReactNode;
}) {
  const t = useTranslations(COMPOSE_MESSAGES[area]);
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const list = useSentList<T>(area, page);
  const withdraw = useWithdraw(area);
  const [target, setTarget] = useState<T | null>(null);
  const items = list.data?.items ?? [];
  const pages = Math.max(1, Math.ceil((list.data?.total ?? 0) / LIST_SIZE));

  function confirm() {
    if (!target?.id) return;
    const row = document.getElementById(`announcement-${target.id}`);
    withdraw.mutate(target.id, {
      onSuccess: () => {
        setTarget(null);
        onWithdrawn();
        // Nút Thu hồi của dòng biến mất: đậu focus lại ở dòng.
        requestAnimationFrame(() => row?.focus());
      },
    });
  }

  return (
    <section aria-labelledby="sent-title" className="flex flex-col gap-3">
      <h2 id="sent-title" className="text-lg font-semibold">
        {t('listTitle')}
      </h2>
      {list.isError ? <LoadError error={list.error} onRetry={() => void list.refetch()} /> : null}
      {list.isPending ? (
        <p role="status" className="text-sm text-muted">
          {tCommon('loading')}
        </p>
      ) : list.data && items.length === 0 ? (
        <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('empty')}</p>
      ) : (
        <ul className="flex flex-col gap-3">
          {items.map((item) => {
            const status = item.status && item.status in TONES ? (item.status as keyof typeof TONES) : 'PENDING';
            const recipients = item.recipients ?? 0;
            return (
              <li key={item.id} id={`announcement-${item.id}`} tabIndex={-1} className="flex flex-col gap-2 rounded-[var(--radius-card)] border border-border bg-surface px-4 py-3 outline-none [overflow-wrap:anywhere] focus-visible:outline-2 focus-visible:outline-accent">
                <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-muted">
                  <StatusPill tone={TONES[status]}>{t(`status.${status}`)}</StatusPill>
                  {isSending(item.status) && recipients === 0 ? null : <span className="num">{t('reached', { n: recipients })}</span>}
                  {item.createdAt ? <time dateTime={item.createdAt}>{format.dateTime(new Date(item.createdAt), { dateStyle: 'medium', timeStyle: 'short' })}</time> : null}
                </div>
                {children(item)}
                {canWithdraw(item) ? (
                  <Button
                    variant="danger"
                    className="min-h-11 self-start"
                    aria-label={t('withdraw.label', { title: item.title ?? '' })}
                    onClick={() => {
                      withdraw.reset();
                      setTarget(item);
                    }}
                  >
                    {t('withdraw.button')}
                  </Button>
                ) : null}
              </li>
            );
          })}
        </ul>
      )}
      {pages > 1 || page > 0 ? (
        <nav aria-label={t('pages')} className="flex items-center justify-between gap-3">
          <Button className="min-h-11" disabled={page === 0} onClick={() => onPage(page - 1)}>
            {t('previous')}
          </Button>
          <span className="num text-sm text-muted">{t('pageOf', { page: page + 1, pages })}</span>
          <Button className="min-h-11" disabled={page >= pages - 1} onClick={() => onPage(page + 1)}>
            {t('next')}
          </Button>
        </nav>
      ) : null}
      {target ? (
        <ConfirmDialog
          title={t('withdraw.title')}
          confirmLabel={t('withdraw.confirm')}
          cancelLabel={t('withdraw.cancel')}
          pending={withdraw.isPending}
          error={withdraw.error}
          onConfirm={confirm}
          onCancel={() => setTarget(null)}
        >
          <p className="font-semibold [overflow-wrap:anywhere]">{target.title}</p>
          <p>{t('withdraw.removes')}</p>
          <p>{t('withdraw.push')}</p>
          <p className="text-muted">{t('withdraw.quota')}</p>
        </ConfirmDialog>
      ) : null}
    </section>
  );
}
