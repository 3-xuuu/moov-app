'use client';

import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { useTranslations } from 'next-intl';
import { ProjectTimeline } from '@/features/activities/ProjectTimeline';
import { RunnerView } from '@/features/workshop/RunnerView';
import type { Project } from '@/features/workshop/model';
import { api } from '@/shared/api/http';

type Entry = { studentId: string; nickname?: string | null };
type Version = Project & { version: number; updatedAt: string };

/**
 * Bài làm của học sinh ở một bài Xưởng App (H2, chỉ đọc): ai đã lưu dự án và dòng thời gian các bản lưu của em. "Xem" chạy bản đó bằng bộ chạy của Xưởng App ở đây (không ghi gì;
 * TinyDB chỉ nằm trong bộ nhớ). Ảnh và âm thanh của dự án không tải ở màn này (api `history/{version}` chỉ trả `design` và `blocks`), nên nơi dự án dùng ảnh sẽ trống.
 * Hiện biệt danh, không tên thật hay liên hệ (api). Chỉ có khi bài đã lưu (có id).
 */
export function AppTeacherView({ activityId }: { activityId: string }) {
  const t = useTranslations('centerAdmin.activityEditor.appWorks');
  const th = useTranslations('centerAdmin.activityEditor.history');
  const entries = useQuery({ queryKey: ['admin', 'app-projects', activityId], queryFn: () => api.get<Entry[]>(`/api/admin/app-projects/${activityId}`), staleTime: 30_000 });
  const [viewing, setViewing] = useState<{ studentId: string; version: number } | null>(null);
  return (
    <section aria-label={t('title')} className="flex flex-col gap-2 border-t border-rule pt-4">
      <h3 className="text-sm font-semibold">{t('title')}</h3>
      <p className="text-xs text-muted">{t('hint')}</p>
      {entries.isPending ? <p className="text-sm text-muted">…</p> : null}
      {entries.isError ? <p className="text-sm text-negative">{t('failed')}</p> : null}
      {entries.data?.length === 0 ? <p className="text-sm text-muted">{t('empty')}</p> : null}
      {entries.data && entries.data.length > 0 ? (
        <ul className="flex flex-col divide-y divide-rule rounded-[var(--radius-control)] border border-control">
          {entries.data.map((entry) => {
            const base = `/api/admin/app-projects/${activityId}/students/${entry.studentId}`;
            return (
              <li key={entry.studentId} className="flex flex-col gap-2 px-3 py-2 text-sm">
                <span className="font-medium">{entry.nickname || t('noNickname')}</span>
                <ProjectTimeline
                  base={base}
                  actions={(version) => {
                    const here = viewing?.studentId === entry.studentId && viewing.version === version.version;
                    return (
                      <button
                        type="button"
                        aria-expanded={here}
                        onClick={() => setViewing(here ? null : { studentId: entry.studentId, version: version.version })}
                        className="min-h-10 font-semibold text-accent-ink underline"
                      >
                        {th(here ? 'hide' : 'view')}
                      </button>
                    );
                  }}
                />
                {viewing?.studentId === entry.studentId ? <AppVersionView key={viewing.version} base={base} version={viewing.version} /> : null}
              </li>
            );
          })}
        </ul>
      ) : null}
    </section>
  );
}

function AppVersionView({ base, version }: { base: string; version: number }) {
  const t = useTranslations('centerAdmin.activityEditor.appWorks');
  const project = useQuery({ queryKey: ['admin', 'app-version', base, version], queryFn: () => api.get<Version>(`${base}/history/${version}`), staleTime: 60_000 });
  if (project.isPending) return <p className="text-sm text-muted">…</p>;
  if (project.isError) return <p role="alert" className="text-sm text-negative">{t('viewFailed')}</p>;
  return (
    <div className="mx-auto w-full max-w-sm">
      <RunnerView project={{ design: project.data.design, blocks: project.data.blocks }} assets={[]} sensorsAllowed />
    </div>
  );
}
