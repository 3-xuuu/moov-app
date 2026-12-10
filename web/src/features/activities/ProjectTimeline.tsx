'use client';

import { useQuery } from '@tanstack/react-query';
import { useState, type ReactNode } from 'react';
import { useFormatter, useTranslations } from 'next-intl';
import { api } from '@/shared/api/http';

/** Một bản trong dòng thời gian (H2). `blocks`, `sprites`, `pages` chỉ có ở Sân khấu Khối và Sân khấu Bé. */
export type TimelineEntry = { version: number; savedAt: string; sizeBytes: number; blocks?: number; sprites?: number; pages?: number; current: boolean };

/**
 * Dòng thời gian bản lưu của MỘT dự án học sinh cho giáo viên (Nhóm 10, H2, chỉ đọc): bản đang lưu rồi các bản cũ giữ lại (`workshop.history_keep` bản, cách nhau ít nhất
 * `workshop.history_interval_minutes` phút). `base` là `/api/admin/<loại>/<bài>/students/<em>`; `actions` vẽ nút của từng bản (xem, tải), nên mỗi loại dự án tự quyết cách mở.
 * Chỉ tải khi giáo viên mở mục này.
 */
export function ProjectTimeline({ base, actions }: { base: string; actions: (entry: TimelineEntry) => ReactNode }) {
  const t = useTranslations('centerAdmin.activityEditor.history');
  const format = useFormatter();
  const [open, setOpen] = useState(false);
  const timeline = useQuery({ queryKey: ['admin', 'project-history', base], queryFn: () => api.get<TimelineEntry[]>(`${base}/history`), enabled: open, staleTime: 15_000 });
  return (
    <div className="flex flex-col gap-2">
      <button type="button" aria-expanded={open} onClick={() => setOpen(!open)} className="min-h-10 self-start font-semibold text-accent-ink underline">
        {t(open ? 'hide' : 'show')}
      </button>
      {open ? (
        <div className="flex flex-col gap-1">
          {timeline.isPending ? <p className="text-sm text-muted">…</p> : null}
          {timeline.isError ? <p role="alert" className="text-sm text-negative">{t('failed')}</p> : null}
          {timeline.data ? (
            <ol aria-label={t('title')} className="flex flex-col divide-y divide-rule rounded-[var(--radius-control)] border border-control">
              {timeline.data.map((entry) => (
                <li key={entry.version} className="flex flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2 text-sm">
                  <span className="font-medium">{t('version', { n: entry.version })}</span>
                  {entry.current ? <span className="rounded-full bg-raised px-2 py-0.5 text-xs font-semibold">{t('current')}</span> : null}
                  <span className="text-muted">{format.dateTime(new Date(entry.savedAt), { dateStyle: 'short', timeStyle: 'short' })}</span>
                  {entry.blocks !== undefined ? <span className="text-muted">{t('meta', { blocks: entry.blocks, sprites: entry.sprites ?? 0 })}</span> : null}
                  <span className="ml-auto flex items-center gap-3">{actions(entry)}</span>
                </li>
              ))}
            </ol>
          ) : null}
          <p className="text-xs text-muted">{t('hint')}</p>
        </div>
      ) : null}
    </div>
  );
}
