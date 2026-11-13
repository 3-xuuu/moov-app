'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { CARD, FOCUS } from './hub/styles';

/**
 * Màn lỗi chung của các nhóm route học sinh (`error.tsx` của `(student)`, `(hub)`, `(plain)`, `(map)`). Có lề safe-area
 * (app cài trên iPhone dùng viewportFit cover) và lối về trang chủ, vì lỗi ở layout làm mất cả thanh điều hướng.
 */
export function RouteError({ reset }: { reset: () => void }) {
  const t = useTranslations();
  return (
    <div className="mx-auto flex max-w-md flex-col gap-4 px-4 pt-[max(env(safe-area-inset-top),1.5rem)] pb-8">
      <div className={`p-5 ${CARD}`}>
        <p role="alert" className="text-base text-site-text">
          {t('errors.generic')}
        </p>
        <div className="mt-4 flex flex-wrap gap-3">
          <button
            type="button"
            onClick={reset}
            className={`h-12 touch-manipulation rounded-2xl bg-site-navy px-5 font-display font-bold text-white ${FOCUS}`}
          >
            {t('common.retry')}
          </button>
          <Link href="/" className={`inline-flex h-12 items-center rounded-2xl px-4 font-display font-bold text-site-navy ${FOCUS}`}>
            {t('student.map.back')}
          </Link>
        </div>
      </div>
    </div>
  );
}
