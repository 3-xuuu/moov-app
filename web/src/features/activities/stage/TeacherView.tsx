'use client';

import { useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { ProjectTimeline } from '@/features/activities/ProjectTimeline';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

type Entry = components['schemas']['StageProjectEntry'];

/**
 * Bài làm của học sinh ở một bài Sân khấu Khối (chỉ đọc): ai đã lưu dự án, bao nhiêu khối và nhân vật, và tải file .sb3 về mở bằng trình soạn khối nào cũng được. Hiện biệt danh,
 * không tên thật hay liên hệ (api). Chỉ có khi bài đã lưu (có id).
 */
export function StageTeacherView({ activityId }: { activityId: string }) {
  const t = useTranslations('centerAdmin.activityEditor.stage');
  const format = useFormatter();
  const entries = useQuery({ queryKey: ['admin', 'stage-projects', activityId], queryFn: () => api.get<Entry[]>(`/api/admin/stage-projects/${activityId}`), staleTime: 30_000 });
  return (
    <section aria-label={t('worksTitle')} className="flex flex-col gap-2 border-t border-rule pt-4">
      <h3 className="text-sm font-semibold">{t('worksTitle')}</h3>
      <p className="text-xs text-muted">{t('worksHint')}</p>
      {entries.isPending ? <p className="text-sm text-muted">…</p> : null}
      {entries.isError ? <p className="text-sm text-negative">{t('worksFailed')}</p> : null}
      {entries.data?.length === 0 ? <p className="text-sm text-muted">{t('worksEmpty')}</p> : null}
      {entries.data && entries.data.length > 0 ? (
        <ul className="flex flex-col divide-y divide-rule rounded-[var(--radius-control)] border border-control">
          {entries.data.map((entry) => {
            const base = `/api/admin/stage-projects/${activityId}/students/${entry.studentId}`;
            return (
              <li key={entry.studentId} className="flex flex-col gap-2 px-3 py-2 text-sm">
                <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
                  <span className="font-medium">{entry.nickname || t('noNickname')}</span>
                  <span className="text-muted">{t('worksMeta', { blocks: entry.blocks ?? 0, sprites: entry.sprites ?? 0 })}</span>
                  {entry.updatedAt ? <span className="text-muted">{format.dateTime(new Date(entry.updatedAt), { dateStyle: 'short', timeStyle: 'short' })}</span> : null}
                  <a className="ml-auto min-h-10 content-center font-semibold text-accent-ink underline" href={`${base}/project.sb3`} download>
                    {t('download')}
                  </a>
                </div>
                <ProjectTimeline
                  base={base}
                  actions={(version) => (
                    <a className="min-h-10 content-center font-semibold text-accent-ink underline" href={`${base}/history/${version.version}/project.sb3`} download>
                      {t('download')}
                    </a>
                  )}
                />
              </li>
            );
          })}
        </ul>
      ) : null}
    </section>
  );
}
