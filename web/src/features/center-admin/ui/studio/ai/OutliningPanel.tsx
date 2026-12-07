'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useRef, useState } from 'react';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useCancelJob } from './aiCourse';

/** Mốc (giây) bắt đầu từng bước. Chỉ là ước lượng để người dùng hình dung, api không báo bước thật của AI. */
const STEP_STARTS = [0, 8, 25, 45] as const;
const STEPS = ['read', 'plan', 'types', 'review'] as const;
/** Quá mốc này thì báo "lâu hơn thường lệ" và gợi ý dừng. */
const SLOW_AFTER = 120;

const clock = (seconds: number) => `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;

/** Nút Dừng: gọi api dừng job và CHỈ khi api nhận thì mới báo cho màn hình quay về form; lỗi mạng thì giữ nguyên màn chờ và báo lỗi (job vẫn chạy, còn đường dẫn `?job=`). */
function StopButton({ jobId, onStopped }: { jobId: string; onStopped: () => void }) {
  const t = useTranslations('centerAdmin.aiCourse.wait');
  const errorText = useErrorMessage();
  const stop = useCancelJob(jobId);
  return (
    <div className="mt-3 flex flex-col items-start gap-2">
      <Button pending={stop.isPending} onClick={() => stop.mutate(undefined, { onSuccess: onStopped })}>
        {t('stop')}
      </Button>
      {stop.isError ? <Notice tone="error">{errorText(stop.error)}</Notice> : null}
    </div>
  );
}

const storageKeyOf = (jobId: string) => `moov:outline-wait:${jobId}`;

/**
 * Màn chờ khi AI lập dàn bài (job OUTLINE, thường 20 đến 60 giây): vòng quay, đồng hồ đã chờ, các bước theo thời gian (ước lượng), khung xương của dàn bài
 * sắp hiện ra và nút Dừng. Dùng cả lúc đang gửi nguồn lên (chưa có `jobId`, không có nút Dừng) lẫn lúc đã có job: màn hình giữ MỘT bản của panel qua cả hai
 * lúc nên đồng hồ không đứt. Đồng hồ tính từ mốc thời gian thật (không đếm nhịp, tab nền bị làm chậm cũng không lệch); mốc được nhớ trong sessionStorage theo mã job
 * nên tải lại trang vẫn đúng. Chỉ tiêu đề và thông báo "lâu" là vùng đọc cho trình đọc màn hình; đồng hồ không đọc mỗi giây. Chuyển động tắt khi người dùng chọn giảm chuyển động.
 */
export function OutliningPanel({ jobId, lessons, activities, onStopped }: { jobId: string | null; lessons: number; activities: number; onStopped: () => void }) {
  const t = useTranslations('centerAdmin.aiCourse.wait');
  const [seconds, setSeconds] = useState(0);
  // Mốc bắt đầu giữ trong ref (không cần vẽ lại khi đổi); mã job tới sau (hết giai đoạn gửi nguồn) thì lấy mốc đã nhớ nếu cũ hơn.
  const startedAt = useRef<number | null>(null);
  useEffect(() => {
    const now = Date.now();
    let start = startedAt.current ?? now;
    if (jobId) {
      try {
        const saved = Number(window.sessionStorage.getItem(storageKeyOf(jobId)));
        if (Number.isFinite(saved) && saved > 0 && saved <= now) start = Math.min(start, saved);
        else window.sessionStorage.setItem(storageKeyOf(jobId), String(start));
      } catch {
        /* sessionStorage bị chặn: chỉ mất khả năng giữ mốc sau khi tải lại */
      }
    }
    startedAt.current = start;
  }, [jobId]);
  useEffect(() => {
    const tick = () => setSeconds(Math.max(0, Math.floor((Date.now() - (startedAt.current ?? Date.now())) / 1000)));
    const first = window.setTimeout(tick, 0);
    const id = window.setInterval(tick, 1000);
    return () => {
      window.clearTimeout(first);
      window.clearInterval(id);
    };
  }, []);

  const uploading = jobId == null;
  const current = uploading ? -1 : STEP_STARTS.reduce<number>((acc, start, index) => (seconds >= start ? index : acc), 0);
  const slow = seconds >= SLOW_AFTER;

  return (
    <div aria-busy="true" className="flex flex-col gap-4">
      <div className="rounded-[var(--radius-card)] bg-accent-soft px-4 py-4 text-accent-ink">
        <div className="flex items-center gap-3">
          <span aria-hidden="true" className="size-6 shrink-0 rounded-full border-[3px] border-accent/30 border-t-accent motion-safe:animate-spin" />
          <div className="min-w-0">
            <p role="status" className="text-base font-semibold">{uploading ? t('uploading') : t('title')}</p>
            <p className="text-sm tabular-nums">{t('elapsed', { time: clock(seconds) })}</p>
          </div>
        </div>
        <div aria-hidden="true" className="mt-3 h-1.5 overflow-hidden rounded-full bg-surface">
          <div className="h-full w-1/3 rounded-full bg-accent motion-safe:animate-[outline-wait_1.4s_linear_infinite]" />
        </div>
        <ol className="mt-3 grid gap-1 text-sm sm:grid-cols-2">
          {STEPS.map((step, index) => {
            const state = index < current ? 'done' : index === current ? 'now' : 'next';
            return (
              <li key={step} aria-current={state === 'now' ? 'step' : undefined} className={`flex items-center gap-2 ${state === 'next' ? 'opacity-60' : ''} ${state === 'now' ? 'font-semibold' : ''}`}>
                <span aria-hidden="true" className="w-4 shrink-0 text-center">
                  {state === 'done' ? '✓' : state === 'now' ? '●' : '○'}
                </span>
                {t(`steps.${step}`)}
              </li>
            );
          })}
        </ol>
        <p className="mt-3 text-xs">{t('stay')}</p>
        {lessons > 0 ? <p className="mt-1 text-xs">{t('target', { lessons, activities })}</p> : null}
        {slow ? <p role="status" className="mt-2 text-sm font-medium">{t('slow')}</p> : null}
        {jobId ? <StopButton jobId={jobId} onStopped={onStopped} /> : null}
      </div>

      {/* Khung xương của dàn bài sắp hiện ra: chương, bài học, bài tập. Chỉ để trang đỡ trống, không phải nội dung thật. */}
      <div aria-hidden="true" className="flex flex-col gap-3">
        {[0, 1, 2].map((module) => (
          <div key={module} className="rounded-[var(--radius-card)] border border-control bg-surface p-4 motion-safe:animate-pulse" style={{ animationDelay: `${module * 150}ms` }}>
            <div className="h-4 w-1/3 rounded bg-raised" />
            <div className="mt-3 flex flex-col gap-2">
              {[0, 1, 2].map((lesson) => (
                <div key={lesson} className="flex items-center gap-3">
                  <div className="size-5 shrink-0 rounded bg-raised" />
                  <div className="h-3 rounded bg-raised" style={{ width: `${70 - lesson * 12 - module * 6}%` }} />
                </div>
              ))}
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
