'use client';

import { useFormatter, useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { use, type MouseEvent } from 'react';
import { AdminContext } from '@/features/center-admin/ui/AdminContext';
import { useNow } from '@/shared/useNow';
import { describeKind } from '../kinds';
import { INBOX_MESSAGES, type InboxArea, type InboxItem } from '../useInbox';

type Props = {
  area: InboxArea;
  items: InboxItem[];
  /** Bảng ở chuông: nội dung dài cắt còn hai dòng. */
  compact?: boolean;
  /** Bấm một dòng (kể cả dòng đã đọc, hay mở ở tab mới). */
  onOpen: (item: InboxItem, event: MouseEvent) => void;
};

/**
 * Các dòng thông báo, chung cho bảng ở chuông và trang. Dòng có nơi tới là link thật (bấm giữa, mở tab mới được); dòng không có nơi tới
 * thì khi chưa đọc là nút đánh dấu đã đọc.
 */
export function InboxList({ area, items, compact = false, onOpen }: Props) {
  const t = useTranslations(INBOX_MESSAGES[area]);
  const tJob = useTranslations('centerAdmin.aiGenerate.jobError');
  const tError = useTranslations('errors');
  const format = useFormatter();
  const locale = useLocale();
  const now = useNow();
  // Khu Moov admin không nằm trong `AdminContext`.
  const role = use(AdminContext)?.role ?? null;
  // Mã lỗi của lượt AI phần lớn có câu riêng ở màn AI; còn lại dùng câu chung theo mã.
  const jobError = (code: string) => (tJob.has(code) ? tJob(code) : tError.has(code) ? tError(code) : null);

  return (
    <ul className="divide-y divide-rule">
      {items.map((item) => {
        const view = describeKind(area, { item, t, format, locale, jobError }, role);
        const Icon = view.icon;
        const updated = item.updatedAt ? new Date(item.updatedAt) : null;
        const content = (
          <>
            <span className={`mt-0.5 grid size-9 shrink-0 place-items-center rounded-full ${view.tone === 'alert' ? 'bg-pill-negative-bg text-pill-negative-ink' : 'bg-accent-soft text-accent-ink'}`}>
              <Icon />
            </span>
            <span className="min-w-0 flex-1 [overflow-wrap:anywhere]">
              <span className={`block text-sm text-ink ${item.read ? 'font-medium' : 'font-bold'}`}>
                {item.read ? null : <span className="sr-only">{t('unreadPrefix')} </span>}
                {view.title}
              </span>
              {view.body ? <span className={`mt-0.5 text-[13px] text-muted ${compact ? 'line-clamp-2' : 'block'}`}>{view.body}</span> : null}
              {updated || item.centerName ? (
                <span className="mt-1 flex min-w-0 items-baseline gap-1.5 text-xs text-muted">
                  {updated && now !== null ? (
                    <time dateTime={updated.toISOString()} title={format.dateTime(updated, { dateStyle: 'medium', timeStyle: 'short' })} className="shrink-0">
                      {/* `now` làm tròn xuống phút nên dòng vừa tạo có giờ "ở tương lai" tới một phút: coi là vừa xong. */}
                      {now - updated.getTime() < 60_000 ? t('justNow') : format.relativeTime(updated, now)}
                    </time>
                  ) : null}
                  {item.centerName ? (
                    <>
                      <span aria-hidden="true">·</span>
                      <span className="min-w-0 truncate">{item.centerName}</span>
                    </>
                  ) : null}
                </span>
              ) : null}
            </span>
            <span aria-hidden="true" className={`mt-1.5 size-2.5 shrink-0 rounded-full ${item.read ? '' : 'bg-negative'}`} />
          </>
        );
        const box = `flex min-h-11 w-full items-start gap-3 px-4 py-3 text-left focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent ${item.read ? '' : 'bg-accent-soft/40'}`;
        return (
          // `tabIndex={-1}`: dòng không link đổi từ nút thành chữ sau khi đọc, focus đậu lại ở dòng thay vì rơi mất.
          <li key={item.id} tabIndex={-1} className="outline-none">
            {view.href ? (
              <Link
                href={view.href}
                prefetch={false}
                onClick={(event) => onOpen(item, event)}
                // Bấm giữa mở tab mới không sinh `click`.
                onAuxClick={(event) => {
                  if (event.button === 1) onOpen(item, event);
                }}
                className={`${box} hover:bg-raised`}
              >
                {content}
              </Link>
            ) : item.read ? (
              <div className={box}>{content}</div>
            ) : (
              <button
                type="button"
                onClick={(event) => {
                  event.currentTarget.closest('li')?.focus();
                  onOpen(item, event);
                }}
                className={`${box} touch-manipulation hover:bg-raised`}
              >
                {content}
              </button>
            )}
          </li>
        );
      })}
    </ul>
  );
}

/** Khung chờ lúc tải lần đầu. */
export function InboxSkeleton({ label }: { label: string }) {
  return (
    <div role="status" className="flex flex-col gap-3 p-4">
      <span className="sr-only">{label}</span>
      {[0, 1, 2].map((index) => (
        <div key={index} aria-hidden="true" className="h-14 animate-pulse rounded-lg bg-raised motion-reduce:animate-none" />
      ))}
    </div>
  );
}
