'use client';

import { useTranslations } from 'next-intl';
import { BookIcon, TypeIcon } from './icons';

export type Pane = 'prompt' | 'write';

const PANES: Pane[] = ['prompt', 'write'];

/** Hai tab "Đề bài" và "Bài viết" ở khổ hẹp. Mũi tên trái, phải đổi tab như mẫu tablist. Phần nội dung có id `<panelId>-prompt` và `<panelId>-write`. */
export function PaneTabs({ pane, onPane, panelId }: { pane: Pane; onPane: (pane: Pane) => void; panelId: string }) {
  const t = useTranslations('student.writingRoom.tabs');
  return (
    <div role="tablist" aria-label={t('label')} className="grid grid-cols-2 gap-1.5 rounded-2xl bg-site-lift p-1.5">
      {PANES.map((value) => (
        <button
          key={value}
          type="button"
          role="tab"
          id={`${panelId}-tab-${value}`}
          aria-selected={pane === value}
          aria-controls={`${panelId}-${value}`}
          tabIndex={pane === value ? 0 : -1}
          onClick={() => onPane(value)}
          onKeyDown={(event) => {
            if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
            event.preventDefault();
            const other: Pane = value === 'prompt' ? 'write' : 'prompt';
            onPane(other);
            document.getElementById(`${panelId}-tab-${other}`)?.focus();
          }}
          className={`flex h-11 touch-manipulation items-center justify-center gap-2 rounded-xl font-display font-bold focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy ${
            pane === value ? 'bg-site-navy text-white' : 'text-site-ink'
          }`}
        >
          {value === 'prompt' ? <BookIcon /> : <TypeIcon />}
          {t(value)}
        </button>
      ))}
    </div>
  );
}
