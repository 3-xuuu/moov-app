'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { isKind } from '@/features/showcase/kinds';
import { ShowcasePreview } from '@/features/showcase/ShowcasePreview';
import { isApiError } from '@/shared/api/http';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { ArrowLeftIcon } from '../hub/icons';
import { BTN_ORANGE, CARD, FOCUS, H2 } from '../hub/styles';
import { useStudentMe } from '../useStudentMe';
import { ItemActions } from './ItemActions';
import { useRemix, useShowcaseItem } from './showcase';

/**
 * Xem và chơi một tác phẩm (G2); nút Remix (G3) sao tác phẩm của bạn thành dự án tự do của em. APP chạy bằng `RunnerView` của Xưởng App, Sân khấu Khối chạy trong trình chạy cách ly (chỉ xem), Sân khấu Bé hiện lời nhắn (chưa có trình chạy trên web).
 * Mục không xem được (chưa duyệt của bạn, đã ẩn, xoá, trung tâm khác) là cùng một "không tìm thấy" như api.
 */
export function ShowcasePlayScreen({ id }: { id: string }) {
  const t = useTranslations('showcase.student');
  const errorText = useErrorMessage();
  const router = useRouter();
  const me = useStudentMe();
  const item = useShowcaseItem(id);
  const remix = useRemix(id);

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
    <Link href="/showcase" className={`inline-flex min-h-11 items-center gap-2 self-start rounded-xl font-display text-sm font-semibold text-site-text-2 hover:text-site-ink ${FOCUS}`}>
      <ArrowLeftIcon size={18} />
      {t('back')}
    </Link>
  );

  if (item.isPending) return <div className="mx-auto h-[50vh] max-w-sm animate-pulse rounded-[var(--radius-card)] bg-site-paper motion-reduce:animate-none" aria-busy="true" />;
  if (item.isError) {
    const off = isApiError(item.error, 'SHOWCASE_OFF');
    return (
      <div className="mx-auto flex w-full max-w-md flex-col gap-3">
        {back}
        {off || isApiError(item.error, 'SHOWCASE_NOT_FOUND') ? (
          <div role="status" className={`flex flex-col gap-1 p-6 text-center ${CARD}`}>
            <h1 className="font-display text-xl font-bold text-site-ink">{off ? t('closedTitle') : t('notFoundTitle')}</h1>
            <p className="text-site-text-2">{off ? t('closedBody') : t('notFound')}</p>
          </div>
        ) : (
          <Notice tone="error">{errorText(item.error)}</Notice>
        )}
      </div>
    );
  }

  const data = item.data;
  const kind = isKind(data.kind) ? data.kind : null;
  return (
    <div className="mx-auto flex w-full max-w-[860px] flex-col gap-4">
      {back}
      <header className="flex flex-col gap-1">
        <h1 className={H2}>{data.title}</h1>
        <p className="text-sm text-site-text-2">
          {kind ? `${t(`kind.${kind}`)} · ` : ''}
          {data.mine ? t('mineBadge') : t('by', { author: data.author ?? '' })}
        </p>
      </header>
      {data.mine && data.status !== 'APPROVED' ? <Notice tone="info">{t(data.status === 'PENDING' ? 'pendingHint' : 'hiddenHint')}</Notice> : null}
      {kind ? <ShowcasePreview kind={kind} base={`/api/student/showcase/items/${id}`} storage={`showcase:${id}`} /> : null}
      {data.mine || kind === 'JR' ? null : (
        <section aria-label={t('remixTitle')} className={`flex flex-col gap-2 p-4 ${CARD}`}>
          <p className="text-sm text-site-text-2">{t('remixHint')}</p>
          <button
            type="button"
            disabled={remix.isPending}
            onClick={() => remix.mutate(undefined, { onSuccess: (created) => router.push(`/showcase/free/${created.id}`) })}
            className={`${BTN_ORANGE} self-start disabled:opacity-60`}
          >
            {remix.isPending ? t('remixing') : t('remix')}
          </button>
          {remix.isError ? <Notice tone="error">{errorText(remix.error)}</Notice> : null}
        </section>
      )}
      <section aria-label={t('reactions')} className={`p-4 ${CARD}`}>
        <ItemActions item={data} onGone={() => router.replace('/showcase')} />
      </section>
    </div>
  );
}
