'use client';

import { useTranslations } from 'next-intl';
import { useRouter } from 'next/navigation';
import { useState } from 'react';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { AlertIcon } from '@/shared/ui/icons';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useCourseArchive } from './courseArchive';

/**
 * "Lưu trữ hoặc xoá khoá" ở cuối Studio (chỉ chủ trung tâm). Lưu trữ nào cũng được và hoàn tác được; xoá hẳn chỉ hiện cho khoá chưa từng
 * xuất bản (api còn kiểm "đã có lô mã" và việc AI đang chạy, trả 409 hiện trong hộp xác nhận).
 */
export function CourseArchiveCard({ courseId, title, published, counts }: { courseId: string; title: string; published: boolean; counts: { modules: number; lessons: number; activities: number } }) {
  const t = useTranslations('centerAdmin.studio.archive');
  const errorText = useErrorMessage();
  const router = useRouter();
  const { archive, remove } = useCourseArchive(courseId);
  const [confirming, setConfirming] = useState<'archive' | 'delete' | null>(null);

  return (
    <section aria-labelledby="course-archive-title" className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <h2 id="course-archive-title" className="text-base font-semibold">
        {t('title')}
      </h2>
      <p className="mt-0.5 text-sm text-muted">{t('hint')}</p>
      <div className="mt-3">
        <Button onClick={() => { archive.reset(); setConfirming('archive'); }}>{t('button')}</Button>
      </div>
      {!published ? (
        <>
          <p className="mt-4 text-sm text-muted">{t('deleteHint')}</p>
          <div className="mt-3">
            <Button variant="danger" onClick={() => { remove.reset(); setConfirming('delete'); }}>
              {t('deleteButton')}
            </Button>
          </div>
        </>
      ) : null}

      {confirming === 'archive' ? (
        <ConfirmDialog
          title={t('confirmTitle')}
          icon={<AlertIcon />}
          confirmLabel={t('confirmButton')}
          cancelLabel={t('keep')}
          pending={archive.isPending}
          error={archive.isError ? errorText(archive.error) : null}
          onConfirm={() => archive.mutate(undefined, { onSuccess: () => setConfirming(null) })}
          onCancel={() => setConfirming(null)}
        >
          <p>{t('confirmBody', { title })}</p>
        </ConfirmDialog>
      ) : null}
      {confirming === 'delete' ? (
        <ConfirmDialog
          title={t('deleteTitle')}
          icon={<AlertIcon />}
          confirmLabel={t('deleteConfirm')}
          cancelLabel={t('keep')}
          pending={remove.isPending}
          error={remove.isError ? errorText(remove.error) : null}
          onConfirm={() => remove.mutate(undefined, { onSuccess: () => router.push('/admin/courses') })}
          onCancel={() => setConfirming(null)}
        >
          <p>{t('deleteBody', { title, ...counts })}</p>
        </ConfirmDialog>
      ) : null}
    </section>
  );
}
