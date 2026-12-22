'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { LinkButton } from '@/shared/ui/LinkButton';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useSellableCourses } from './queries';
import { ShopFrame } from './ShopTabs';

/** Trang giới thiệu khoá cho phụ huynh: mỗi khoá đã xuất bản có một trang tự dựng, trung tâm thêm phần riêng (ảnh, giáo viên chấm bài, cảm nhận, liên hệ). */
export function LandingsScreen() {
  const t = useTranslations('centerAdmin.shop.landings');
  const errorText = useErrorMessage();
  const courses = useSellableCourses();
  const published = (courses.data?.items ?? []).filter((course) => course.publishedAt && !course.archivedAt);
  return (
    <ShopFrame>
      <div className="flex max-w-[760px] flex-col gap-4">
        <p className="text-sm text-muted">{t('subtitle')}</p>
        {courses.isPending ? (
          <p role="status" className="text-sm text-muted">…</p>
        ) : courses.isError ? (
          <Notice tone="error">{errorText(courses.error)}</Notice>
        ) : published.length === 0 ? (
          <p className="text-sm text-muted">{t('empty')}</p>
        ) : (
          <ul className="flex flex-col gap-3">
            {published.map((course) => (
              <li key={course.id} className="flex flex-col gap-3 rounded-[var(--radius-card)] bg-raised p-4 sm:flex-row sm:items-center sm:justify-between">
                <p className="min-w-0 font-semibold break-words">{course.title}</p>
                <LinkButton href={`/admin/courses/${course.id}/intro?from=shop`}>
                  {t('edit')}
                </LinkButton>
              </li>
            ))}
          </ul>
        )}
        <Link href="/admin/shop/products" className="text-sm font-medium text-accent-ink underline">
          {t('productsHint')}
        </Link>
      </div>
    </ShopFrame>
  );
}
