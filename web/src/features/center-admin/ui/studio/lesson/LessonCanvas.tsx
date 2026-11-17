'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { ActivityPlayer } from '@/features/activities/ActivityPlayer';
import { parseActivity } from '@/features/activities/types';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Delivered = components['schemas']['Delivered'];

export const previewKey = (courseId: string, activityId: string) => ['admin', 'activity-preview', courseId, activityId] as const;

/**
 * Canvas xem trước (Figma V6-03, cột giữa): bài đang chọn dựng ĐÚNG như học sinh thấy, từ bản nháp đã lưu (api `/preview`: cùng
 * đường phát của học sinh, không đáp án, đã xáo). Tự lưu nên xem trước luôn theo kịp phần đã sửa; chữ đang gõ dở thì hiện sau lần tự
 * lưu kế tiếp. Chỉ để xem: nút nộp và bỏ qua không bấm được.
 */
export function LessonCanvas({ courseId, activityId, index, total }: { courseId: string; activityId: string | null; index: number; total: number }) {
  const t = useTranslations('centerAdmin.lessonEditor');
  const errorText = useErrorMessage();
  const [device, setDevice] = useState<'laptop' | 'phone'>('laptop');
  const preview = useQuery({
    queryKey: previewKey(courseId, activityId ?? ''),
    queryFn: () => api.get<Delivered>(`/api/admin/courses/${courseId}/activities/${activityId}/preview`),
    enabled: activityId !== null,
    // Đổi sau mỗi lần tự lưu (invalidate); không tải lại khi đổi tab: mỗi lần tải ORDER và MATCH xáo lại, màn nháy.
    staleTime: Infinity,
    refetchOnWindowFocus: false,
  });
  const activity = preview.data ? parseActivity(preview.data.type, preview.data.content) : null;
  const percent = total > 0 ? Math.round((index / total) * 100) : 0;

  return (
    <section aria-labelledby="canvas-title" className="flex min-w-0 flex-col gap-3">
      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
        <h2 id="canvas-title" className="sr-only">
          {t('canvas')}
        </h2>
        <div role="group" aria-label={t('device')} className="inline-flex gap-0.5 rounded-[9px] bg-raised p-[3px]">
          {(['laptop', 'phone'] as const).map((value) => (
            <button
              key={value}
              type="button"
              aria-pressed={device === value}
              onClick={() => setDevice(value)}
              className={`h-9 rounded-[7px] px-3 text-[13px] font-semibold focus-visible:outline-2 focus-visible:outline-accent ${
                device === value ? 'bg-surface text-ink shadow-[0_1px_2px_rgba(15,23,42,0.12)]' : 'text-muted hover:text-ink'
              }`}
            >
              {t(`devices.${value}`)}
            </button>
          ))}
        </div>
        <p className="text-[13px] text-muted">{t('canvasHint')}</p>
      </div>

      <div className="rounded-[var(--radius-card)] border border-border bg-raised p-3 sm:p-6">
        <div className={`kid-scope mx-auto w-full overflow-hidden rounded-[18px] bg-surface p-4 sm:p-5 ${device === 'phone' ? 'max-w-[390px]' : 'max-w-[760px]'}`}>
          {activityId === null ? (
            <p className="py-16 text-center text-sm text-muted">{t('canvasEmpty')}</p>
          ) : preview.isPending ? (
            <p className="py-16 text-center text-sm text-muted">…</p>
          ) : preview.isError ? (
            <Notice tone="error">{errorText(preview.error)}</Notice>
          ) : activity ? (
            <>
              <div className="flex items-center gap-3" aria-hidden="true">
                <span className="grid size-8 flex-none place-items-center rounded-full bg-raised text-muted">×</span>
                <span className="h-2.5 flex-1 overflow-hidden rounded-full bg-accent-track">
                  <span className="block h-full rounded-full bg-positive" style={{ width: `${percent}%` }} />
                </span>
                <span className="num text-sm font-semibold text-muted">
                  {index}/{total}
                </span>
              </div>
              {/* key: nội dung đã lưu đổi thì player dựng lại từ đầu (không giữ lựa chọn của lần xem trước). */}
              <div className="mt-4" key={preview.dataUpdatedAt}>
                <ActivityPlayer activity={activity} initial={null} onChange={noop} />
              </div>
              <div className="mt-5 flex justify-end gap-3" aria-hidden="true">
                <span className="inline-flex h-11 items-center rounded-[12px] border-2 border-control px-4 text-sm font-semibold text-muted">{t('skip')}</span>
                <span className="inline-flex h-11 items-center rounded-[12px] bg-site-orange px-5 text-sm font-bold text-white shadow-[0_3px_0_var(--site-orange-edge)]">{t('check')}</span>
              </div>
            </>
          ) : (
            <Notice tone="error">{t('previewUnreadable')}</Notice>
          )}
        </div>
      </div>
    </section>
  );
}

function noop() {}
