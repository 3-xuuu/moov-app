'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { isKind } from '@/features/showcase/kinds';
import { isApiError } from '@/shared/api/http';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { CARD, FOCUS } from '../hub/styles';
import { useDeleteFreeProject, useFreeProjects, type FreeProject } from './showcase';

/**
 * "Dự án tự do" (G3): các bản remix của em, không thuộc bài nào và không chấm điểm. Em xem, chạy thử và xoá được (chưa sửa được: trình sửa còn gắn với bài tập).
 * Chỉ tiêu đề và nhãn "Remix từ dự án của <biệt danh>": không chữ tự do, không tên thật.
 */
export function FreeProjects() {
  const t = useTranslations('showcase.student');
  const errorText = useErrorMessage();
  const list = useFreeProjects();
  const [removing, setRemoving] = useState<FreeProject | null>(null);
  const remove = useDeleteFreeProject();

  if (list.isPending) return <p className="text-base text-site-text-2">{t('loading')}</p>;
  if (list.isError) {
    if (isApiError(list.error, 'SHOWCASE_OFF')) {
      return (
        <div role="status" className={`mx-auto flex max-w-md flex-col items-center gap-2 p-6 text-center ${CARD}`}>
          <h2 className="font-display text-xl font-bold text-site-ink">{t('closedTitle')}</h2>
          <p className="text-base text-site-text-2">{t('closedBody')}</p>
        </div>
      );
    }
    return <Notice tone="error">{errorText(list.error)}</Notice>;
  }
  return (
    <section aria-label={t('tabFree')} className="flex flex-col gap-4">
      <p className="text-base text-site-text-2">{t('freeHint')}</p>
      {list.data.length === 0 ? (
        <p className={`p-6 text-center text-base text-site-text-2 ${CARD}`}>{t('emptyFree')}</p>
      ) : (
        <ul className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {list.data.map((project) => (
            <li key={project.id}>
              <FreeCard project={project} onRemove={() => setRemoving(project)} />
            </li>
          ))}
        </ul>
      )}
      {removing ? (
        <ConfirmDialog
          title={t('freeDeleteTitle')}
          confirmLabel={t('freeDeleteConfirm')}
          cancelLabel={t('cancel')}
          pending={remove.isPending}
          error={remove.isError ? errorText(remove.error) : null}
          onCancel={() => {
            setRemoving(null);
            remove.reset();
          }}
          onConfirm={() => remove.mutate(removing.id ?? '', { onSuccess: () => { setRemoving(null); remove.reset(); } })}
        >
          <p>{t('freeDeleteBody', { title: removing.title ?? '' })}</p>
        </ConfirmDialog>
      ) : null}
    </section>
  );
}

function FreeCard({ project, onRemove }: { project: FreeProject; onRemove: () => void }) {
  const t = useTranslations('showcase.student');
  const kind = isKind(project.kind) ? project.kind : null;
  return (
    <article className={`flex h-full flex-col gap-3 p-4 ${CARD}`}>
      <div className="flex items-center gap-2">{kind ? <span className="rounded-full bg-site-cyan-soft px-2.5 py-1 text-xs font-bold text-site-ink">{t(`kind.${kind}`)}</span> : null}</div>
      <h2 className="font-display text-lg font-bold text-site-ink">{project.title}</h2>
      <p className="text-sm text-site-text-2">{t('remixOf', { author: project.sourceAuthor ?? '' })}</p>
      {project.unavailable ? (
        <p className="text-sm text-site-text-2">{t('freeUnavailable')}</p>
      ) : (
        <Link href={`/showcase/free/${project.id}`} className={`inline-flex min-h-11 items-center justify-center rounded-xl bg-site-navy px-4 font-display text-sm font-bold text-white ${FOCUS}`}>
          {t('play')}
          <span className="sr-only"> {project.title}</span>
        </Link>
      )}
      <button type="button" onClick={onRemove} className={`mt-auto min-h-11 rounded-xl border-2 border-site-lift px-3 text-sm font-semibold text-site-ink hover:bg-site-paper ${FOCUS}`}>
        {t('delete')}
        <span className="sr-only"> {project.title}</span>
      </button>
    </article>
  );
}
