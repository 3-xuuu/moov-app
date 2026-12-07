'use client';

import { useTranslations } from 'next-intl';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { clock, Spinner, useElapsed, useEtaSeconds } from './aiWait';
import type { AiJob } from './aiGenerate';

/**
 * Khối chờ khi AI soạn bài tập cho MỘT bài học: tiến độ thật (số bài đã xong trên số bài yêu cầu, api ghi từng bài ngay khi xong), danh sách bài đã soạn
 * (tên và dạng, chưa chọn được: chọn ở bước duyệt khi job xong) và khung chờ cho phần còn lại. Lúc chưa có dữ liệu job (đang gửi nguồn lên, job vừa tạo) dùng
 * số bài giáo viên đã yêu cầu (`requested`) làm tổng. Đồng hồ ẩn khỏi trình đọc màn hình (đổi mỗi giây); vùng đọc là cả mục "Duyệt đề xuất" của màn hình (không đặt thêm vùng đọc lồng nhau ở đây).
 */
export function GenerateWait({ job, requested }: { job: AiJob | undefined; requested: number }) {
  const t = useTranslations('centerAdmin.aiGenerate.review');
  const tType = useTranslations('centerAdmin.activityType');
  const total = Math.max(job?.total ?? requested, 1);
  const drafts = job?.drafts ?? [];
  const done = Math.min(drafts.length, total);
  const seconds = useElapsed(job?.createdAt);
  const waiting = Math.max(total - done, 0);
  const left = useEtaSeconds(done, waiting);

  return (
    <div className="mt-3 flex flex-col gap-3">
      <div className="rounded-[var(--radius-card)] bg-accent-soft px-4 py-3 text-accent-ink">
        <div className="flex items-center gap-3">
          <Spinner />
          <div className="min-w-0">
            <p className="text-sm font-semibold">
              {t('runningTitle')}
            </p>
            <p className="text-sm tabular-nums">{t('runningCount', { done, total })}</p>
          </div>
        </div>
        <div className="mt-2">
          <ProgressBar done={done} total={total} label={t('progress')} trackClass="h-2 bg-surface" />
        </div>
        <p aria-hidden="true" className="mt-2 text-xs tabular-nums">
          {t('elapsed', { time: clock(seconds) })}
          {left != null ? ` · ${t('left', { time: clock(left) })}` : ''}
        </p>
        <p className="mt-1 text-xs">{t('running')}</p>
      </div>

      <ul className="flex flex-col divide-y divide-control rounded-[var(--radius-card)] border border-control bg-surface">
        {drafts.map((draft) => (
          <li key={draft.index} className="flex items-center gap-3 px-4 py-2.5">
            <span aria-hidden="true" className="w-4 shrink-0 text-center text-sm text-pill-positive-ink">
              ✓
            </span>
            <span className="min-w-0">
              <span className="block break-words text-sm">{draft.title}</span>
              <span className="block text-xs text-muted">{tType.has(draft.type) ? tType(draft.type) : draft.type}</span>
            </span>
          </li>
        ))}
        {Array.from({ length: waiting }, (_, i) => (
          <li key={`wait-${i}`} className="flex items-center gap-3 px-4 py-2.5">
            {i === 0 ? <Spinner size="sm" /> : <span aria-hidden="true" className="size-4 shrink-0 rounded-full bg-raised" />}
            <span className="min-w-0 flex-1">
              {i === 0 ? <span className="block text-sm text-muted">{t('waitingItem')}</span> : <span aria-hidden="true" className="block h-3 w-1/2 rounded bg-raised motion-safe:animate-pulse" />}
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}
