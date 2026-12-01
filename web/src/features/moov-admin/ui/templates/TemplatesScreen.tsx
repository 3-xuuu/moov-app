'use client';

import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useSourceCourses, useTemplateAction, useTemplateList, type TemplateSummary } from './queries';

/**
 * Mẫu khoá học (C2; api `/api/moov-admin/templates`): Moov admin soạn khung trống (chương, bài học, mục tiêu, gợi ý loại bài tập), xuất bản cho trung tâm dùng hoặc ẩn,
 * xoá. "Lấy khung từ khoá MOOV" mở bộ soạn với khung dựng từ một khoá của trung tâm MOOV (chuyển khoá kho cũ sang mẫu). Chưa có frame Figma (plan mục 4.7): dựng theo
 * màn Thế giới có sẵn.
 */
export function TemplatesScreen() {
  const t = useTranslations('moovAdmin.templates');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const templates = useTemplateList();
  const sources = useSourceCourses();
  const [pick, setPick] = useState('');

  return (
    <>
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
          <p className="mt-1 max-w-[720px] text-sm text-muted">{t('subtitle')}</p>
        </div>
        <Link href="/moov-admin/templates/new" className="inline-flex h-10 items-center rounded-[var(--radius-control)] bg-primary px-4 text-sm font-medium text-white hover:opacity-90">
          {t('add')}
        </Link>
      </div>

      <section aria-labelledby="from-course-title" className="mt-5 rounded-[var(--radius-card)] border border-border bg-surface p-4">
        <h2 id="from-course-title" className="text-sm font-semibold">
          {t('fromCourse.title')}
        </h2>
        <p className="mt-1 text-sm text-muted">{t('fromCourse.hint')}</p>
        {sources.isError ? <div className="mt-2"><Notice tone="error">{errorText(sources.error)}</Notice></div> : null}
        <div className="mt-3 flex flex-wrap items-center gap-3">
          <label htmlFor="from-course" className="sr-only">
            {t('fromCourse.title')}
          </label>
          <select
            id="from-course"
            value={pick}
            onChange={(event) => setPick(event.target.value)}
            className="block h-10 min-w-0 max-w-full flex-1 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track sm:max-w-sm"
          >
            <option value="">{t('fromCourse.placeholder')}</option>
            {(sources.data ?? []).map((course) => (
              <option key={course.id} value={course.id}>
                {course.title}
              </option>
            ))}
          </select>
          {pick ? (
            <Link href={`/moov-admin/templates/new?fromCourse=${pick}`} className="inline-flex h-10 items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium hover:bg-raised">
              {t('fromCourse.go')}
            </Link>
          ) : (
            <span className="text-xs text-muted">{(sources.data ?? []).length === 0 && sources.isSuccess ? t('fromCourse.none') : null}</span>
          )}
        </div>
      </section>

      <div className="mt-5">
        {templates.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : templates.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(templates.error)}</Notice>
            <Button onClick={() => templates.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : templates.data.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-border bg-surface p-5 text-sm text-muted">{t('empty')}</p>
        ) : (
          <ul aria-label={t('title')} className="flex flex-col gap-3">
            {templates.data.map((template) => (template.id ? <Row key={template.id} template={template} /> : null))}
          </ul>
        )}
      </div>
    </>
  );
}

function Row({ template }: { template: TemplateSummary }) {
  const t = useTranslations('moovAdmin.templates');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const id = template.id ?? '';
  const action = useTemplateAction(id);
  const [confirming, setConfirming] = useState(false);
  const published = Boolean(template.publishedAt);
  const error = action.publish.error ?? action.unpublish.error ?? action.remove.error;
  const pending = action.publish.isPending || action.unpublish.isPending;

  return (
    <li className="rounded-[var(--radius-card)] border border-border bg-surface p-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="text-base font-semibold">{template.title}</h2>
            <StatusPill tone={published ? 'positive' : 'neutral'}>{published ? t('published') : t('hidden')}</StatusPill>
          </div>
          <p className="num mt-1 text-sm text-muted">
            {t('counts', { modules: template.modules ?? 0, lessons: template.lessons ?? 0, activities: template.activities ?? 0 })} · {template.teachingLanguage?.toUpperCase()}
            {(template.levels ?? []).length > 0 ? ` · ${(template.levels ?? []).join(', ')}` : ''}
          </p>
          {template.updatedAt ? <p className="mt-0.5 text-xs text-muted">{t('updated', { time: format.dateTime(new Date(template.updatedAt), { dateStyle: 'medium', timeStyle: 'short' }) })}</p> : null}
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Link href={`/moov-admin/templates/${id}`} className="inline-flex h-10 items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium hover:bg-raised">
            {t('edit')}
          </Link>
          {published ? (
            <Button pending={action.unpublish.isPending} disabled={pending} onClick={() => action.unpublish.mutate()}>
              {t('unpublish')}
            </Button>
          ) : (
            <Button variant="primary" pending={action.publish.isPending} disabled={pending} onClick={() => action.publish.mutate()}>
              {t('publish')}
            </Button>
          )}
          <Button variant="danger" onClick={() => setConfirming(true)} disabled={pending}>
            {t('delete')}
          </Button>
        </div>
      </div>
      {error ? (
        <div className="mt-3">
          <Notice tone="error">{errorText(error)}</Notice>
        </div>
      ) : null}
      {confirming ? (
        <ConfirmDialog
          title={t('deleteTitle', { title: template.title ?? '' })}
          confirmLabel={t('delete')}
          cancelLabel={t('cancel')}
          pending={action.remove.isPending}
          error={action.remove.isError ? errorText(action.remove.error) : null}
          onCancel={() => setConfirming(false)}
          onConfirm={() => action.remove.mutate(undefined, { onSuccess: () => setConfirming(false) })}
        >
          {t('deleteBody')}
        </ConfirmDialog>
      ) : null}
    </li>
  );
}
