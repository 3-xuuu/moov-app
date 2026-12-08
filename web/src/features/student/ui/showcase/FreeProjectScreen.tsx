'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useState } from 'react';
import { isKind } from '@/features/showcase/kinds';
import { ShowcasePreview } from '@/features/showcase/ShowcasePreview';
import { isApiError } from '@/shared/api/http';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { ArrowLeftIcon } from '../hub/icons';
import { BTN_ORANGE, CARD, FOCUS, H2 } from '../hub/styles';
import { useStudentMe } from '../useStudentMe';
import { useDeleteFreeProject, useFreeProject } from './showcase';

/**
 * Xem và chạy thử một dự án tự do (G3): cùng trình chạy với phòng trưng bày (APP bằng `RunnerView`, Sân khấu Khối chỉ chạy), nhưng đường api là của riêng em (`/api/student/free-projects/<id>`).
 * Chưa sửa được: trình sửa của Xưởng App và Sân khấu Khối còn gắn với bài tập. Dự án của bạn hay đã xoá là cùng một "không tìm thấy" như api.
 */
export function FreeProjectScreen({ id }: { id: string }) {
  const t = useTranslations('showcase.student');
  const errorText = useErrorMessage();
  const router = useRouter();
  const me = useStudentMe();
  const project = useFreeProject(id);
  const remove = useDeleteFreeProject();
  const [confirming, setConfirming] = useState(false);

  if (me.isPending) return null;
  if (!me.data) {
    return (
      <div className={`mx-auto max-w-md p-6 text-center ${CARD}`}>
        <p className="text-base text-site-text-2">{t('signedOut')}</p>
        <Link href="/" className={`${BTN_ORANGE} mt-4`}>
          {t('signIn')}
        </Link>
      </div>
    );
  }

  const back = (
    <Link href="/showcase?tab=free" className={`inline-flex min-h-11 items-center gap-2 self-start rounded-xl font-display text-sm font-semibold text-site-text-2 hover:text-site-ink ${FOCUS}`}>
      <ArrowLeftIcon size={18} />
      {t('backFree')}
    </Link>
  );

  if (project.isPending) return <div className="mx-auto h-[50vh] max-w-sm animate-pulse rounded-[var(--radius-card)] bg-site-paper motion-reduce:animate-none" aria-busy="true" />;
  if (project.isError) {
    const off = isApiError(project.error, 'SHOWCASE_OFF');
    return (
      <div className="mx-auto flex w-full max-w-md flex-col gap-3">
        {back}
        {off || isApiError(project.error, 'FREE_PROJECT_NOT_FOUND') ? (
          <div role="status" className={`flex flex-col gap-1 p-6 text-center ${CARD}`}>
            <h1 className="font-display text-xl font-bold text-site-ink">{off ? t('closedTitle') : t('freeNotFoundTitle')}</h1>
            <p className="text-site-text-2">{off ? t('closedBody') : t('freeNotFound')}</p>
          </div>
        ) : (
          <Notice tone="error">{errorText(project.error)}</Notice>
        )}
      </div>
    );
  }

  const data = project.data;
  const kind = isKind(data.kind) ? data.kind : null;
  return (
    <div className="mx-auto flex w-full max-w-[860px] flex-col gap-4">
      {back}
      <header className="flex flex-col gap-1">
        <h1 className={H2}>{data.title}</h1>
        <p className="text-sm text-site-text-2">
          {kind ? `${t(`kind.${kind}`)} · ` : ''}
          {t('remixOf', { author: data.sourceAuthor ?? '' })}
        </p>
      </header>
      {data.unavailable ? <Notice tone="info">{t('freeUnavailable')}</Notice> : <Notice tone="info">{t('freeViewOnly')}</Notice>}
      {kind && !data.unavailable ? <ShowcasePreview kind={kind} base={`/api/student/free-projects/${id}`} storage={`free:${id}`} /> : null}
      <section aria-label={t('tabFree')} className={`flex flex-wrap items-center gap-2 p-4 ${CARD}`}>
        {data.sourceItemId ? (
          <Link href={`/showcase/${data.sourceItemId}`} className={`inline-flex min-h-11 items-center rounded-xl border-2 border-site-lift px-3 text-sm font-semibold text-site-ink hover:bg-site-paper ${FOCUS}`}>
            {t('seeSource')}
          </Link>
        ) : null}
        <button type="button" onClick={() => setConfirming(true)} className={`ml-auto min-h-11 rounded-xl border-2 border-site-lift px-3 text-sm font-semibold text-site-ink hover:bg-site-paper ${FOCUS}`}>
          {t('delete')}
        </button>
      </section>
      {confirming ? (
        <ConfirmDialog
          title={t('freeDeleteTitle')}
          confirmLabel={t('freeDeleteConfirm')}
          cancelLabel={t('cancel')}
          pending={remove.isPending}
          error={remove.isError ? errorText(remove.error) : null}
          onCancel={() => {
            setConfirming(false);
            remove.reset();
          }}
          onConfirm={() => remove.mutate(id, { onSuccess: () => router.replace('/showcase?tab=free') })}
        >
          <p>{t('freeDeleteBody', { title: data.title ?? '' })}</p>
        </ConfirmDialog>
      ) : null}
    </div>
  );
}
