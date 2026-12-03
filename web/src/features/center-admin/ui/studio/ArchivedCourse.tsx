'use client';

import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useState } from 'react';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { AlertIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useCourseArchive } from './courseArchive';
import type { CourseTree } from './courseTree';

/**
 * Studio của khoá ĐÃ LƯU TRỮ: chỉ xem (api từ chối mọi lần sửa và xuất bản bằng 409 COURSE_ARCHIVED), nên màn này không dựng các ô sửa.
 * Chủ trung tâm khôi phục được; khoá chưa từng xuất bản còn xoá hẳn được.
 */
export function ArchivedCourse({ courseId, tree, isOwner }: { courseId: string; tree: CourseTree; isOwner: boolean }) {
  const t = useTranslations('centerAdmin.studio');
  const ta = useTranslations('centerAdmin.studio.archive');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const router = useRouter();
  const { restore, remove } = useCourseArchive(courseId);
  const [deleting, setDeleting] = useState(false);

  const modules = tree.modules ?? [];
  const lessons = modules.reduce((sum, module) => sum + (module.lessons ?? []).length, 0);
  const activities = modules.reduce((sum, module) => sum + (module.lessons ?? []).reduce((inner, lesson) => inner + (lesson.activities ?? []).length, 0), 0);
  const date = tree.archivedAt ? format.dateTime(new Date(tree.archivedAt), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '';

  return (
    <div>
      <Link href="/admin/courses" className="text-sm text-muted underline-offset-2 hover:underline">
        {t('back')}
      </Link>
      <div className="mt-2 flex flex-wrap items-center gap-3">
        <h1 className="min-w-0 flex-1 text-2xl leading-8 font-semibold tracking-[-0.01em]">{tree.title}</h1>
        <StatusPill tone="neutral">{ta('archivedStatus')}</StatusPill>
        {isOwner ? (
          <Button variant="primary" pending={restore.isPending} onClick={() => restore.mutate()}>
            {ta('restore')}
          </Button>
        ) : null}
      </div>
      <p className="num mt-1 text-sm text-muted">{t('summary', { modules: modules.length, lessons })}</p>

      <div className="mt-4 flex max-w-[720px] flex-col gap-4">
        <Notice tone="warning">
          <strong className="block">{ta('archivedTitle')}</strong>
          {ta('archivedBody', { date })}
        </Notice>
        {restore.isError ? <Notice tone="error">{errorText(restore.error)}</Notice> : null}
        {!isOwner ? <p className="text-sm text-muted">{ta('onlyOwner')}</p> : null}
        {isOwner && !tree.publishedAt ? (
          <div>
            <p className="mb-3 text-sm text-muted">{ta('deleteHint')}</p>
            <Button variant="danger" onClick={() => { remove.reset(); setDeleting(true); }}>
              {ta('deleteButton')}
            </Button>
          </div>
        ) : null}
      </div>

      {deleting ? (
        <ConfirmDialog
          title={ta('deleteTitle')}
          icon={<AlertIcon />}
          confirmLabel={ta('deleteConfirm')}
          cancelLabel={ta('keep')}
          pending={remove.isPending}
          error={remove.isError ? errorText(remove.error) : null}
          onConfirm={() => remove.mutate(undefined, { onSuccess: () => router.push('/admin/courses') })}
          onCancel={() => setDeleting(false)}
        >
          <p>{ta('deleteBody', { title: tree.title ?? '', modules: modules.length, lessons, activities })}</p>
        </ConfirmDialog>
      ) : null}
    </div>
  );
}
