'use client';

import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { useFormatter, useTranslations } from 'next-intl';
import { JrViewer } from '@/features/showcase/JrViewer';
import { ProjectTimeline } from '@/features/activities/ProjectTimeline';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

type Entry = components['schemas']['JrProjectEntry'];

/**
 * Bài làm của học sinh ở một bài Sân khấu Bé (J3, chỉ đọc): ai đã lưu dự án, số khối, nhân vật, trang; "Xem" chơi dự án của em ngay ở đây (cùng khung cách ly, chế độ `look`), vì file
 * "moov-jr v1" tải về không mở được bằng trình soạn nào khác. File tải về dùng được làm dự án mẫu (tải lên ở mục Dự án mẫu). Hiện biệt danh, không tên thật hay liên hệ (api).
 * Chỉ có khi bài đã lưu (có id).
 */
export function JrTeacherView({ activityId }: { activityId: string }) {
  const t = useTranslations('centerAdmin.activityEditor.jr');
  const format = useFormatter();
  const [open, setOpen] = useState<string | null>(null);
  const entries = useQuery({ queryKey: ['admin', 'jr-projects', activityId], queryFn: () => api.get<Entry[]>(`/api/admin/jr-projects/${activityId}`), staleTime: 30_000 });
  const studentBase = (studentId: string) => `/api/admin/jr-projects/${activityId}/students/${studentId}`;
  const fileUrl = (studentId: string) => `${studentBase(studentId)}/project.json`;
  const [viewing, setViewing] = useState<{ studentId: string; version: number } | null>(null);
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
            const studentId = entry.studentId ?? '';
            const name = entry.nickname || t('noNickname');
            const showing = open === studentId;
            return (
              <li key={studentId} className="flex flex-col gap-2 px-3 py-2 text-sm">
                <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
                  <span className="font-medium">{name}</span>
                  <span className="text-muted">{t('worksMeta', { blocks: entry.blocks ?? 0, sprites: entry.sprites ?? 0, pages: entry.pages ?? 0 })}</span>
                  {entry.updatedAt ? <span className="text-muted">{format.dateTime(new Date(entry.updatedAt), { dateStyle: 'short', timeStyle: 'short' })}</span> : null}
                  <span className="ml-auto flex items-center gap-3">
                    <button
                      type="button"
                      aria-expanded={showing}
                      aria-label={t(showing ? 'hideWork' : 'viewWork', { name })}
                      onClick={() => setOpen(showing ? null : studentId)}
                      className="min-h-10 font-semibold text-accent-ink underline"
                    >
                      {t(showing ? 'hide' : 'view')}
                    </button>
                    <a className="min-h-10 content-center font-semibold text-accent-ink underline" href={fileUrl(studentId)} download>
                      {t('download')}
                    </a>
                  </span>
                </div>
                {showing ? <JrViewer fileUrl={fileUrl(studentId)} /> : null}
                <ProjectTimeline
                  base={studentBase(studentId)}
                  actions={(entry) => {
                    const here = viewing?.studentId === studentId && viewing.version === entry.version;
                    return (
                      <>
                        <button
                          type="button"
                          aria-expanded={here}
                          onClick={() => setViewing(here ? null : { studentId, version: entry.version })}
                          className="min-h-10 font-semibold text-accent-ink underline"
                        >
                          {t(here ? 'hide' : 'view')}
                        </button>
                        <a className="min-h-10 content-center font-semibold text-accent-ink underline" href={`${studentBase(studentId)}/history/${entry.version}/project.json`} download>
                          {t('download')}
                        </a>
                      </>
                    );
                  }}
                />
                {viewing?.studentId === studentId ? <JrViewer key={viewing.version} fileUrl={`${studentBase(studentId)}/history/${viewing.version}/project.json`} /> : null}
              </li>
            );
          })}
        </ul>
      ) : null}
    </section>
  );
}
