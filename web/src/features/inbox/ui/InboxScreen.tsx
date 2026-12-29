'use client';

import { useTranslations } from 'next-intl';
import { useSearchParams } from 'next/navigation';
import { useEffect, useRef, type MouseEvent } from 'react';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { useReplaceQuery } from '@/shared/useReplaceQuery';
import { INBOX_MESSAGES, useInboxList, useMarkRead, type InboxArea, type InboxItem } from '../useInbox';
import { InboxList, InboxSkeleton } from './InboxList';
import { MarkAllButton } from './MarkAllButton';

const PAGE_SIZE = 20;

/** Trang thông báo của một khu. Bộ lọc và số trang nằm trên URL (`?filter=unread&page=`). */
export function InboxScreen({ area }: { area: InboxArea }) {
  const t = useTranslations(INBOX_MESSAGES[area]);
  const tCommon = useTranslations('common');
  const params = useSearchParams();
  const replaceQuery = useReplaceQuery();
  const unreadOnly = params.get('filter') === 'unread';
  const page = Math.max(0, Math.floor(Number(params.get('page') ?? 0)) || 0);
  const feed = useInboxList(area, { unread: unreadOnly, page, size: PAGE_SIZE });
  const markOne = useMarkRead(area);
  const markAll = useMarkRead(area);
  const items = feed.data?.items ?? [];
  const total = feed.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  // Các dòng rời danh sách (đã đọc ở bộ lọc Chưa đọc) có thể để trang đang xem nằm quá cuối.
  const pastEnd = feed.data !== undefined && !feed.isPlaceholderData && !feed.isFetching && items.length === 0 && page > 0 && page >= pages;

  // Đang sang trang của dòng vừa bấm: dòng cuối cùng của trang cuối đọc xong là danh sách rỗng, đổi URL lúc này sẽ huỷ lần chuyển trang đó.
  const leaving = useRef(false);

  useEffect(() => {
    if (pastEnd && !leaving.current) replaceQuery((query) => goTo(query, pages - 1));
  });

  function open(item: InboxItem, event: MouseEvent) {
    const newTab = event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey;
    if (!newTab && event.currentTarget instanceof HTMLAnchorElement) leaving.current = true;
    // Bắn rồi quên: đánh dấu hỏng không được cản việc mở trang, dòng vẫn chưa đọc nên lần sau thấy lại.
    if (!item.read && item.id !== undefined) markOne.mutate([item.id]);
  }

  function setFilter(unread: boolean) {
    replaceQuery((query) => {
      if (unread) query.set('filter', 'unread');
      else query.delete('filter');
      query.delete('page');
    });
  }

  return (
    <div className="flex w-full max-w-[760px] flex-col gap-4">
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div role="group" aria-label={t('filterLabel')} className="flex flex-wrap gap-2">
          {[false, true].map((unread) => (
            <button
              key={String(unread)}
              type="button"
              aria-pressed={unreadOnly === unread}
              onClick={() => setFilter(unread)}
              className={`min-h-11 touch-manipulation rounded-full px-4 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                unreadOnly === unread ? 'bg-primary text-white' : 'border border-control bg-surface text-ink hover:bg-raised'
              }`}
            >
              {t(unread ? 'unread' : 'all')}
            </button>
          ))}
        </div>
        <MarkAllButton label={t('markAll')} disabled={markAll.isPending || (feed.data?.unread ?? 0) === 0} onClick={() => markAll.mutate(undefined)} />
      </div>
      {markAll.isError ? <ErrorNotice error={markAll.error} onRetry={() => markAll.mutate(undefined)} /> : null}

      {/* Lượt hỏi lại ở nền bị lỗi thì giữ các dòng đang có. */}
      {feed.isError && !feed.data ? (
        <LoadError error={feed.error} onRetry={() => feed.refetch()} />
      ) : feed.isPending || pastEnd ? (
        <div className="rounded-[var(--radius-card)] border border-border bg-surface">
          <InboxSkeleton label={tCommon('loading')} />
        </div>
      ) : items.length === 0 ? (
        <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-8 text-center text-sm text-muted">{t(unreadOnly ? 'emptyUnread' : 'empty')}</p>
      ) : (
        <div className="overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface">
          <InboxList area={area} items={items} onOpen={open} />
        </div>
      )}

      {pages > 1 ? (
        <nav aria-label={t('pages')} className="flex items-center justify-between gap-3">
          <Button className="min-h-11" disabled={page === 0 || feed.isPlaceholderData} onClick={() => replaceQuery((query) => goTo(query, page - 1))}>
            {t('previous')}
          </Button>
          <span aria-live="polite" className="num text-sm text-muted">
            {t('pageOf', { page: page + 1, pages })}
          </span>
          <Button className="min-h-11" disabled={page >= pages - 1 || feed.isPlaceholderData} onClick={() => replaceQuery((query) => goTo(query, page + 1))}>
            {t('next')}
          </Button>
        </nav>
      ) : null}
    </div>
  );
}

function goTo(query: URLSearchParams, page: number) {
  if (page > 0) query.set('page', String(page));
  else query.delete('page');
}
