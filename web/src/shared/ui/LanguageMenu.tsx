'use client';

import { useLocale } from 'next-intl';
import { useRouter } from 'next/navigation';
import { useEffect, useId, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import { LANGUAGES, locales, rememberLocale, withoutLang, type Locale } from '@/i18n/config';

/**
 * Menu đổi ngôn ngữ (B29), dùng chung cho trang công khai (`LocaleSwitch`) và hai khu quản trị (`LocaleSelect`): ghi cookie mà `i18n/request.ts` đọc rồi tải lại dữ liệu trang từ server
 * (URL không đổi). Là nút mở danh sách nút (disclosure), không phải `role="menu"`: Tab đi qua được, mũi tên và Home/End cũng được, Esc đóng và trả focus về nút.
 * Tên truy cập bắt đầu bằng đúng chữ đang hiện ("VI") để lệnh giọng nói "bấm VI" khớp (WCAG 2.5.3).
 */
export function LanguageMenu({ label, icon, buttonClass, panelClass, itemClass }: {
  label: string;
  /** Hiện trước mã ngôn ngữ trên nút. */
  icon: ReactNode;
  buttonClass: string;
  /** Vị trí ngang, nền, viền của danh sách. */
  panelClass: string;
  itemClass: string;
}) {
  const current = useLocale() as Locale;
  const router = useRouter();
  const [open, setOpen] = useState(false);
  const panelId = useId();
  const root = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);
  const list = useRef<HTMLUListElement>(null);

  useEffect(() => {
    if (!open) return;
    list.current?.querySelector<HTMLButtonElement>('[aria-current="true"]')?.focus();
    function onPointer(event: PointerEvent) {
      if (root.current && !root.current.contains(event.target as Node)) setOpen(false);
    }
    document.addEventListener('pointerdown', onPointer);
    return () => document.removeEventListener('pointerdown', onPointer);
  }, [open]);

  function close() {
    setOpen(false);
    button.current?.focus();
  }

  function choose(locale: Locale) {
    close();
    // `?lang=` trên địa chỉ thắng cookie (request.ts): phải bỏ khỏi địa chỉ thì lựa chọn mới có hiệu lực. Tải lại cả trang để layout gốc đổi theo.
    const clean = withoutLang(window.location.pathname, window.location.search);
    if (locale === current && !clean) return;
    rememberLocale(locale);
    if (clean) window.location.replace(clean + window.location.hash);
    else router.refresh();
  }

  function onKeyDown(event: KeyboardEvent) {
    if (!open) return;
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      close();
      return;
    }
    const items = [...(list.current?.querySelectorAll<HTMLButtonElement>('button') ?? [])];
    const at = items.indexOf(document.activeElement as HTMLButtonElement);
    const next = { ArrowDown: at + 1, ArrowUp: at < 0 ? -1 : at - 1, Home: 0, End: -1 }[event.key];
    if (next === undefined) return;
    event.preventDefault();
    items.at(next % items.length)?.focus();
  }

  return (
    <div
      ref={root}
      className="relative"
      onKeyDown={onKeyDown}
      // Tab ra khỏi menu thì đóng. Safari không cho nút nhận focus khi bấm (`relatedTarget` null): bấm ra ngoài đã có `pointerdown` lo.
      onBlur={(event) => {
        if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) setOpen(false);
      }}
    >
      <button
        ref={button}
        type="button"
        aria-expanded={open}
        aria-controls={panelId}
        aria-label={`${current.toUpperCase()}. ${label}: ${LANGUAGES[current].name}`}
        onClick={() => setOpen((value) => !value)}
        className={buttonClass}
      >
        {icon}
        {current.toUpperCase()}
      </button>
      <ul ref={list} id={panelId} hidden={!open} aria-label={label} className={`absolute top-full z-50 mt-2 w-56 max-w-[calc(100vw-2rem)] rounded-xl border p-1.5 shadow-[0_12px_24px_rgba(11,31,68,0.14)] ${panelClass}`}>
        {locales.map((locale) => (
          <li key={locale}>
            <button
              type="button"
              lang={LANGUAGES[locale].tag}
              aria-current={locale === current ? 'true' : undefined}
              onClick={() => choose(locale)}
              className={`flex min-h-11 w-full touch-manipulation items-center justify-between gap-3 rounded-lg px-3 text-left text-[15px] font-semibold focus-visible:outline-2 focus-visible:-outline-offset-2 ${itemClass}`}
            >
              {LANGUAGES[locale].name}
              {locale === current ? <span aria-hidden="true">✓</span> : null}
            </button>
          </li>
        ))}
      </ul>
    </div>
  );
}
