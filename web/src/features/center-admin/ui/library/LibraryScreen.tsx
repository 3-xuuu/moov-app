'use client';

/* eslint-disable @next/next/no-img-element -- ảnh hành tinh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { planetImage, worldOfCourse } from '@/shared/worlds';
import { useAdminSession } from '../AdminContext';
import { useLibrary, useLibraryMembership, type LibraryCourse } from './queries';

/**
 * Kho giáo trình Moov (Figma V5-13; plan mục 4.8, api B1): khoá Moov soạn sẵn, mỗi khoá một thẻ (hành tinh của thế giới, tên,
 * số bài và đề thi), "Thêm vào app" (chỉ OWNER) hoặc nhãn đã thêm, và "Xem trước". Khác Figma: không có cấp độ và độ tuổi
 * (khoá chưa có trường đó), không có nhãn "Mới" và "Sắp có" (kho chỉ liệt kê khoá đã xuất bản).
 */
export function LibraryScreen() {
  const t = useTranslations('centerAdmin.library');
  const errorText = useErrorMessage();
  const session = useAdminSession();
  const library = useLibrary();
  const items = library.data?.items ?? [];
  const total = library.data?.total ?? 0;

  return (
    <div className="flex flex-col gap-5">
      <div>
        <h1 className="text-2xl leading-8 font-bold">{t('title')}</h1>
        <p className="mt-1 text-sm text-muted">{t('subtitle')}</p>
      </div>
      <Notice tone="info">{session.isMoov ? t('moovCenter') : t('liveUpdates')}</Notice>
      {library.isError ? <Notice tone="error">{errorText(library.error)}</Notice> : null}
      {library.isPending ? <p className="text-sm text-muted">…</p> : null}
      {library.isSuccess && items.length === 0 ? (
        <p className="rounded-[var(--radius-card)] border border-border bg-surface p-5 text-sm text-muted">{t('empty')}</p>
      ) : null}
      {/* Kho đọc một trang 100 khoá mới nhất (useLibrary); kho lớn hơn thì nói rõ, chưa phân trang ở giao diện. */}
      {total > items.length ? <p className="text-sm text-muted">{t('showing', { shown: items.length, total })}</p> : null}
      {items.length > 0 ? (
        <ul className="grid grid-cols-1 gap-5 sm:grid-cols-2 xl:grid-cols-3">
          {items.map((course) => (course.id ? <CourseCard key={course.id} course={course} /> : null))}
        </ul>
      ) : null}
    </div>
  );
}

function CourseCard({ course }: { course: LibraryCourse }) {
  const t = useTranslations('centerAdmin.library');
  const tWorld = useTranslations('student.worlds');
  const session = useAdminSession();
  const errorText = useErrorMessage();
  const id = course.id ?? '';
  const { add } = useLibraryMembership(id);
  const world = worldOfCourse(id, course.world);

  return (
    <li className="flex flex-col overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface">
      <div className="grid h-40 place-items-center bg-raised">
        <img src={planetImage(world)} alt="" width={140} height={140} loading="lazy" className="size-[140px] object-contain" />
      </div>
      <div className="flex flex-1 flex-col gap-1 p-4">
        <p className="text-xs font-semibold text-muted">{tWorld(world.slug)}</p>
        <h2 className="text-base leading-snug font-semibold">{course.title}</h2>
        <p className="num text-sm text-muted">{t('counts', { lessons: course.lessons ?? 0, exams: course.exams ?? 0 })}</p>
        {add.isError ? (
          <div className="mt-2">
            <Notice tone="error">{errorText(add.error)}</Notice>
          </div>
        ) : null}
        <div className="mt-auto flex items-center justify-between gap-3 pt-4">
          {course.added ? (
            <StatusPill tone="positive">{t('added')}</StatusPill>
          ) : session.role === 'OWNER' && !session.isMoov ? (
            <Button variant="primary" pending={add.isPending} onClick={() => add.mutate()}>
              {t('add')}
            </Button>
          ) : (
            <StatusPill tone="neutral">{t('notAdded')}</StatusPill>
          )}
          <Link
            href={`/admin/library/${id}`}
            aria-label={t('previewNamed', { title: course.title ?? '' })}
            className="inline-flex min-h-10 items-center text-sm font-semibold text-accent hover:underline"
          >
            {t('preview')}
          </Link>
        </div>
      </div>
    </li>
  );
}
