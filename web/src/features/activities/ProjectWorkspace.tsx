'use client';

import { useTranslations } from 'next-intl';
import { useSyncExternalStore, type ReactNode } from 'react';

/** Từ 1280 px trở lên đề bài đứng cột trái, khung làm bài choán phần còn lại (cần rộng ít nhất 1024 px cho trình soạn Scratch). */
const SPLIT = '(min-width: 1280px)';

function subscribe(onChange: () => void) {
  const query = window.matchMedia(SPLIT);
  query.addEventListener('change', onChange);
  return () => query.removeEventListener('change', onChange);
}

function useSplit() {
  return useSyncExternalStore(subscribe, () => window.matchMedia(SPLIT).matches, () => false);
}

/** Màn dưới 1280 px (điện thoại, máy tính bảng): đề bài gập sẵn để khung làm bài hiện ngay ở màn đầu (em mở ra khi cần đọc lại). */
const PHONE = '(max-width: 1279px)';

function subscribePhone(onChange: () => void) {
  const query = window.matchMedia(PHONE);
  query.addEventListener('change', onChange);
  return () => query.removeEventListener('change', onChange);
}

function usePhone() {
  return useSyncExternalStore(subscribePhone, () => window.matchMedia(PHONE).matches, () => false);
}

/**
 * Bố cục chung của bài thực hành (Sân khấu Bé, Sân khấu Khối, Xưởng App). Khung làm bài là việc chính của em nên phải thấy ngay ở màn đầu, không phải cuộn qua đề bài.
 * Màn rộng (từ 1280 px): đề bài và tiêu chí ở cột trái (đứng yên khi cuộn), khung làm bài bên phải, cao theo màn hình. Màn hẹp: đề bài gập được trên khung làm bài (gập sẵn).
 *
 * @param aside đề bài và danh sách tiêu chí
 * @param live có khung làm bài thật (không có thì là xem trước ở Studio: giữ cột đơn, không tràn khỏi khung của Studio)
 */
export function ProjectWorkspace({ aside, children, live = true, fill = false }: { aside: ReactNode; children: ReactNode; live?: boolean; fill?: boolean }) {
  const t = useTranslations('student.learn');
  const split = useSplit();
  const phone = usePhone();
  // Bài thực hành đang làm: trình soạn chiếm hết chiều ngang/cao còn lại, đề bài và tiêu chí gập trên đầu (như Scratch).
  if (fill && live) {
    return (
      <div className="relative flex min-h-0 flex-1 flex-col gap-2">
        <details className="group shrink-0 rounded-lg border border-control bg-surface md:mr-[var(--tools-w,0px)]">
          <summary className="flex min-h-11 cursor-pointer list-none items-center justify-between gap-2 rounded-lg px-3 text-sm font-semibold [&::-webkit-details-marker]:hidden">
            {t('projectBrief')}
            <span aria-hidden="true" className="text-muted transition-transform group-open:rotate-180">
              ▾
            </span>
          </summary>
          <div className="flex max-h-[40dvh] flex-col gap-3 overflow-y-auto px-3 pb-3">{aside}</div>
        </details>
        <div className="flex min-h-0 flex-1 flex-col">{children}</div>
      </div>
    );
  }
  if (split && live) {
    return (
      <div className="relative left-1/2 grid w-[min(1400px,calc(100vw-3rem))] -translate-x-1/2 grid-cols-[260px_minmax(0,1fr)] items-start gap-5">
        <div className="sticky top-24 flex max-h-[calc(100dvh-14rem)] flex-col gap-4 overflow-y-auto pr-1">{aside}</div>
        <div className="min-w-0">{children}</div>
      </div>
    );
  }
  if (!live) {
    return (
      <div className="flex flex-col gap-4">
        {aside}
        {children}
      </div>
    );
  }
  return (
    <div className="flex flex-col gap-3">
      <details key={phone ? 'phone' : 'wide'} open={!phone} className="group rounded-lg border border-control bg-surface">
        <summary className="flex min-h-11 cursor-pointer list-none items-center justify-between gap-2 rounded-lg px-3 text-sm font-semibold [&::-webkit-details-marker]:hidden">
          {t('projectBrief')}
          <span aria-hidden="true" className="text-muted transition-transform group-open:rotate-180">
            ▾
          </span>
        </summary>
        <div className="flex flex-col gap-4 px-3 pb-3">{aside}</div>
      </details>
      {children}
    </div>
  );
}
