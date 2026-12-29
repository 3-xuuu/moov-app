'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import type { MouseEvent, Ref } from 'react';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { INBOX_MESSAGES, INBOX_PAGE, useInboxList, useMarkRead, type InboxArea, type InboxItem } from '../useInbox';
import { InboxList, InboxSkeleton } from './InboxList';
import { MarkAllButton } from './MarkAllButton';

export const PANEL_SIZE = 10;

type Props = {
  id: string;
  area: InboxArea;
  ref: Ref<HTMLDivElement>;
  /** Rời bảng để sang trang khác. */
  onLeave: () => void;
};

/** Bảng thả xuống ở chuông (máy tính): 10 dòng mới nhất, đọc hết, sang trang đầy đủ. Không chặn phần còn lại của trang. */
export function InboxPanel({ id, area, ref, onLeave }: Props) {
  const t = useTranslations(INBOX_MESSAGES[area]);
  const tCommon = useTranslations('common');
  const feed = useInboxList(area, { unread: false, page: 0, size: PANEL_SIZE });
  const markOne = useMarkRead(area);
  const markAll = useMarkRead(area);
  const items = feed.data?.items ?? [];

  function open(item: InboxItem, event: MouseEvent) {
    // Bắn rồi quên: đánh dấu hỏng không được cản việc mở trang, dòng vẫn chưa đọc nên lần sau thấy lại.
    if (!item.read && item.id !== undefined) markOne.mutate([item.id]);
    // Mở ở tab mới thì bảng ở lại; dòng không link thì cũng ở lại.
    const newTab = event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey;
    if (!newTab && event.currentTarget instanceof HTMLAnchorElement) onLeave();
  }

  return (
    <div
      id={id}
      ref={ref}
      role="dialog"
      aria-labelledby={`${id}-title`}
      tabIndex={-1}
      className="absolute top-full right-0 z-30 mt-2 flex max-h-[min(36rem,calc(100dvh-5rem))] w-[380px] flex-col overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface text-left shadow-lg outline-none"
    >
      <div className="flex items-center justify-between gap-2 border-b border-border py-1.5 pr-2 pl-4">
        <h2 id={`${id}-title`} className="min-w-0 text-base font-bold">
          {t('title')}
        </h2>
        <MarkAllButton label={t('markAll')} disabled={markAll.isPending || (feed.data?.unread ?? 0) === 0} onClick={() => markAll.mutate(undefined)} />
      </div>
      <div className="min-h-0 flex-1 overflow-y-auto overscroll-contain">
        {markAll.isError ? (
          <div className="p-3">
            <ErrorNotice error={markAll.error} onRetry={() => markAll.mutate(undefined)} />
          </div>
        ) : null}
        {/* Lượt hỏi lại ở nền bị lỗi thì giữ các dòng đang có. */}
        {feed.isError && !feed.data ? (
          <LoadError error={feed.error} onRetry={() => feed.refetch()} className="p-3" />
        ) : feed.isPending ? (
          <InboxSkeleton label={tCommon('loading')} />
        ) : items.length === 0 ? (
          <p className="px-4 py-8 text-center text-sm text-muted">{t('empty')}</p>
        ) : (
          <InboxList area={area} items={items} compact onOpen={open} />
        )}
      </div>
      <Link
        href={INBOX_PAGE[area]}
        onClick={onLeave}
        className="flex min-h-11 shrink-0 items-center justify-center border-t border-border px-4 text-sm font-semibold text-accent-ink hover:bg-raised focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent"
      >
        {t('viewAll')}
      </Link>
    </div>
  );
}
