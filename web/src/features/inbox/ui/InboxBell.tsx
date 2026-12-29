'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { useEffect, useId, useRef, useState } from 'react';
import { BellIcon } from '@/shared/ui/icons';
import { INBOX_MESSAGES, INBOX_PAGE, type InboxArea } from '../useInbox';
import { InboxPanel } from './InboxPanel';

type Props = {
  area: InboxArea;
  /** Điện thoại: chuông là link sang thẳng trang. Máy tính: mở bảng. */
  place: 'phone' | 'desktop';
  /** Số chưa đọc (`useUnreadCount`). */
  unread: number;
};

const BUTTON = 'relative grid size-11 shrink-0 touch-manipulation place-items-center rounded-lg text-ink hover:bg-raised focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent';

export function InboxBell({ area, place, unread }: Props) {
  return place === 'phone' ? <PhoneBell area={area} unread={unread} /> : <DesktopBell area={area} unread={unread} />;
}

function Face({ unread }: { unread: number }) {
  return (
    <span className="[&>svg]:size-5">
      <BellIcon />
      {unread > 0 ? (
        <span aria-hidden="true" className="num absolute top-0.5 right-0 grid h-[18px] min-w-[18px] place-items-center rounded-full bg-negative px-1 text-[11px] leading-none font-bold text-white">
          {unread > 99 ? '99+' : unread}
        </span>
      ) : null}
    </span>
  );
}

function PhoneBell({ area, unread }: { area: InboxArea; unread: number }) {
  const t = useTranslations(INBOX_MESSAGES[area]);
  const here = usePathname().endsWith(INBOX_PAGE[area]);
  return (
    <Link href={INBOX_PAGE[area]} aria-label={t('bell', { n: unread })} aria-current={here ? 'page' : undefined} className={BUTTON}>
      <Face unread={unread} />
    </Link>
  );
}

/**
 * Chuông mở bảng: Esc và bấm ra ngoài thì đóng, focus về chuông (bấm vào một ô hay nút khác thì focus ở lại chỗ vừa bấm); Tab ra khỏi
 * bảng cũng đóng. Đổi trang (kể cả nút Back) thì bảng tự đóng vì nó gắn với đường dẫn lúc mở.
 */
function DesktopBell({ area, unread }: { area: InboxArea; unread: number }) {
  const t = useTranslations(INBOX_MESSAGES[area]);
  const pathname = usePathname();
  const [openedAt, setOpenedAt] = useState<string | null>(null);
  const open = openedAt === pathname;
  const id = useId();
  const root = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);
  const panel = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!open) return;
    // Bảng canh mép phải theo chuông; thanh trên chật (1024px, tên trung tâm dài) thì mép trái tràn ra ngoài: đẩy sang phải cho đủ.
    const overflow = 8 - (panel.current?.getBoundingClientRect().left ?? 8);
    if (panel.current && overflow > 0) panel.current.style.right = `${-overflow}px`;
    panel.current?.focus();
    const keydown = (event: KeyboardEvent) => {
      if (event.key !== 'Escape' || event.defaultPrevented) return;
      setOpenedAt(null);
      button.current?.focus();
    };
    // `click` (không phải `pointerdown`): lúc này trình duyệt đã chuyển focus xong, nên trả focus về chuông không bị ghi đè.
    const click = (event: MouseEvent) => {
      if (!(event.target instanceof Node) || root.current?.contains(event.target)) return;
      setOpenedAt(null);
      const focused = document.activeElement;
      if (!focused || focused === document.body || root.current?.contains(focused)) button.current?.focus();
    };
    document.addEventListener('keydown', keydown);
    document.addEventListener('click', click, true);
    return () => {
      document.removeEventListener('keydown', keydown);
      document.removeEventListener('click', click, true);
    };
  }, [open]);

  return (
    <div
      ref={root}
      className="relative"
      onBlur={(event) => {
        if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) setOpenedAt(null);
      }}
    >
      <button
        ref={button}
        type="button"
        aria-label={t('bell', { n: unread })}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-controls={open ? id : undefined}
        onClick={() => setOpenedAt(open ? null : pathname)}
        className={BUTTON}
      >
        <Face unread={unread} />
      </button>
      {open ? <InboxPanel id={id} area={area} ref={panel} onLeave={() => setOpenedAt(null)} /> : null}
    </div>
  );
}
