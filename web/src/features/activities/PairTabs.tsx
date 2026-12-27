'use client';

import type { ReactNode } from 'react';

export type PairTab<P extends string> = { value: P; label: string; icon: ReactNode; /** Tiến độ hiện trên tab (`45/60`); có thì bỏ hình: điện thoại 360px không đủ chỗ cho cả ba. */ count?: string };

/**
 * Hai tab ở khổ hẹp cho bài có hai nửa phải xem qua lại (đề và bài viết, đoạn văn và câu hỏi). Mũi tên trái, phải đổi tab như mẫu tablist.
 * Phần nội dung có id `<panelId>-<value>`, tab có id `<panelId>-tab-<value>`.
 */
export function PairTabs<P extends string>({ tabs, value, onChange, panelId, label }: { tabs: [PairTab<P>, PairTab<P>]; value: P; onChange: (value: P) => void; panelId: string; label: string }) {
  return (
    <div role="tablist" aria-label={label} className="grid grid-cols-2 gap-1.5 rounded-2xl bg-site-lift p-1.5">
      {tabs.map((tab, index) => (
        <button
          key={tab.value}
          type="button"
          role="tab"
          id={`${panelId}-tab-${tab.value}`}
          aria-selected={value === tab.value}
          aria-controls={`${panelId}-${tab.value}`}
          tabIndex={value === tab.value ? 0 : -1}
          onClick={() => onChange(tab.value)}
          onKeyDown={(event) => {
            if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
            event.preventDefault();
            const other = tabs[1 - index].value;
            onChange(other);
            document.getElementById(`${panelId}-tab-${other}`)?.focus();
          }}
          className={`flex h-11 touch-manipulation items-center justify-center gap-2 rounded-xl font-display font-bold focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy ${
            value === tab.value ? 'bg-site-navy text-white' : 'text-site-ink'
          }`}
        >
          {tab.count ? null : tab.icon}
          {tab.label}
          {tab.count ? (
            <span aria-hidden="true" className="num rounded-lg bg-white px-2 py-0.5 text-[13px] text-site-ink">
              {tab.count}
            </span>
          ) : null}
        </button>
      ))}
    </div>
  );
}
