'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { SHOWCASE_KINDS, isKind, type ShowcaseKind } from '@/features/showcase/kinds';
import { isApiError } from '@/shared/api/http';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useStudentMe } from '../useStudentMe';
import { BTN_ORANGE, CARD, FOCUS, H2 } from '../hub/styles';
import { ItemActions } from './ItemActions';
import { FreeProjects } from './FreeProjects';
import { SHOWCASE_PAGE_SIZE, useShowcaseList, useShowcaseMine, type ShowcaseItem, type ShowcaseMine } from './showcase';
import { SubmitDialog } from './SubmitDialog';

type View = 'all' | 'mine' | 'free';
const KIND_FILTERS: readonly (ShowcaseKind | null)[] = [null, ...SHOWCASE_KINDS];

/**
 * Phòng trưng bày (Nhóm 10, G2): tác phẩm ĐÃ DUYỆT của các bạn cùng trung tâm (lọc theo loại), thả cảm xúc, báo cáo; tab "Của em" có trạng thái và nút xoá; tab "Dự án tự do" (G3) là các bản remix của em; nút "Chia sẻ dự án".
 * Không có chữ tự do ở đâu: tên tác phẩm do giáo viên duyệt, người xem chỉ thấy biệt danh. Công tắc `showcase.enabled` tắt thì api trả 403 `SHOWCASE_OFF` và màn hiện trạng thái đóng.
 */
export function ShowcaseScreen({ initialView = 'all' }: { initialView?: View }) {
  const t = useTranslations('showcase.student');
  const me = useStudentMe();
  const [view, setView] = useState<View>(initialView);
  const [kind, setKind] = useState<ShowcaseKind | null>(null);
  const [page, setPage] = useState(0);
  const [sharing, setSharing] = useState(false);
  const [sent, setSent] = useState(false);
  const list = useShowcaseList(kind, page);
  // Cỡ trang là cỡ api THỰC SỰ dùng (api chặn theo `showcase.page_size_max`), không phải cỡ ta xin.
  const total = list.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / (list.data?.size || SHOWCASE_PAGE_SIZE)));
  // Danh sách co lại (có tác phẩm bị ẩn hay xoá) khi em đang ở trang cuối: lùi về trang cuối còn có mục, không để trang trống.
  // Điều chỉnh state ngay lúc render (cách React cho phép, không cần effect): chỉ khi dữ liệu là của CHÍNH trang này.
  if (list.data && !list.isPlaceholderData && page > pages - 1) setPage(pages - 1);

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
  if (isApiError(list.error, 'SHOWCASE_OFF')) return <Closed />;

  return (
    <div className="mx-auto flex w-full max-w-[1100px] flex-col gap-5">
      <header className="flex flex-wrap items-center gap-3">
        <div className="min-w-0 flex-1">
          <h1 className={H2}>{t('title')}</h1>
          <p className="mt-1 text-base text-site-text-2">{t('subtitle')}</p>
        </div>
        <button type="button" onClick={() => { setSent(false); setSharing(true); }} className={BTN_ORANGE}>
          {t('share')}
        </button>
      </header>
      {sent ? <Notice tone="success">{t('submitted')}</Notice> : null}

      <div role="tablist" aria-label={t('title')} className="flex gap-2">
        {(['all', 'mine', 'free'] as const).map((value) => (
          <button
            key={value}
            type="button"
            role="tab"
            aria-selected={view === value}
            onClick={() => setView(value)}
            className={`min-h-11 rounded-xl border-2 px-4 font-display text-sm font-semibold ${FOCUS} ${view === value ? 'border-site-cyan bg-site-cyan-soft text-site-ink' : 'border-site-lift bg-white text-site-text-2'}`}
          >
            {t(value === 'all' ? 'tabAll' : value === 'mine' ? 'tabMine' : 'tabFree')}
          </button>
        ))}
      </div>

      {view === 'all' ? (
        <>
          <div role="group" aria-label={t('filter')} className="flex flex-wrap gap-2">
            {KIND_FILTERS.map((value) => (
              <button
                key={value ?? 'ALL'}
                type="button"
                aria-pressed={kind === value}
                onClick={() => { setKind(value); setPage(0); }}
                className={`min-h-11 rounded-full border-2 px-4 text-sm font-semibold ${FOCUS} ${kind === value ? 'border-site-navy bg-site-navy text-white' : 'border-site-lift bg-white text-site-text-2'}`}
              >
                {value ? t(`kind.${value}`) : t('kindAll')}
              </button>
            ))}
          </div>
          <Gallery list={list} kind={kind} />
          {pages > 1 ? (
            <nav aria-label={t('pages')} className="flex items-center justify-center gap-3">
              <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)} className={`min-h-11 rounded-xl border-2 border-site-lift bg-white px-4 font-semibold disabled:opacity-50 ${FOCUS}`}>
                {t('prev')}
              </button>
              <span className="num text-sm text-site-text-2">{t('pageOf', { page: page + 1, pages })}</span>
              <button type="button" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)} className={`min-h-11 rounded-xl border-2 border-site-lift bg-white px-4 font-semibold disabled:opacity-50 ${FOCUS}`}>
                {t('next')}
              </button>
            </nav>
          ) : null}
        </>
      ) : view === 'mine' ? (
        <MineList />
      ) : (
        <FreeProjects />
      )}

      {sharing ? (
        <SubmitDialog
          onClose={() => setSharing(false)}
          onSubmitted={() => {
            setSharing(false);
            setSent(true);
            setView('mine');
          }}
        />
      ) : null}
    </div>
  );
}

function Closed() {
  const t = useTranslations('showcase.student');
  return (
    <div role="status" className={`mx-auto flex max-w-md flex-col items-center gap-2 p-6 text-center ${CARD}`}>
      <h1 className="font-display text-xl font-bold text-site-ink">{t('closedTitle')}</h1>
      <p className="text-base text-site-text-2">{t('closedBody')}</p>
    </div>
  );
}

function Gallery({ list, kind }: { list: ReturnType<typeof useShowcaseList>; kind: ShowcaseKind | null }) {
  const t = useTranslations('showcase.student');
  const errorText = useErrorMessage();
  if (list.isPending) return <p className="text-base text-site-text-2">{t('loading')}</p>;
  if (list.isError) return <Notice tone="error">{errorText(list.error)}</Notice>;
  const items = list.data?.items ?? [];
  if (items.length === 0) return <p className={`p-6 text-center text-base text-site-text-2 ${CARD}`}>{kind ? t('emptyKind') : t('empty')}</p>;
  return (
    <ul className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
      {items.map((item) => (
        <li key={item.id}>
          <ItemCard item={item} />
        </li>
      ))}
    </ul>
  );
}

function ItemCard({ item }: { item: ShowcaseItem }) {
  const t = useTranslations('showcase.student');
  const kind = isKind(item.kind) ? item.kind : null;
  return (
    <article className={`flex h-full flex-col gap-3 p-4 ${CARD}`}>
      <div className="flex items-center gap-2">
        {kind ? <span className="rounded-full bg-site-cyan-soft px-2.5 py-1 text-xs font-bold text-site-ink">{t(`kind.${kind}`)}</span> : null}
        {item.mine ? <span className="rounded-full bg-site-orange-soft px-2.5 py-1 text-xs font-bold text-site-orange-ink">{t('mineBadge')}</span> : null}
      </div>
      <h2 className="font-display text-lg font-bold text-site-ink">
        <Link href={`/showcase/${item.id}`} className={`rounded underline-offset-2 hover:underline ${FOCUS}`}>
          {item.title}
        </Link>
      </h2>
      <p className="text-sm text-site-text-2">{t('by', { author: item.author ?? '' })}</p>
      <Link href={`/showcase/${item.id}`} className={`inline-flex min-h-11 items-center justify-center rounded-xl bg-site-navy px-4 font-display text-sm font-bold text-white ${FOCUS}`}>
        {t('play')}
        <span className="sr-only"> {item.title}</span>
      </Link>
      <div className="mt-auto">
        <ItemActions item={item} />
      </div>
    </article>
  );
}

function MineList() {
  const t = useTranslations('showcase.student');
  const errorText = useErrorMessage();
  const mine = useShowcaseMine();
  if (mine.isPending) return <p className="text-base text-site-text-2">{t('loading')}</p>;
  if (mine.isError) return isApiError(mine.error, 'SHOWCASE_OFF') ? <Closed /> : <Notice tone="error">{errorText(mine.error)}</Notice>;
  if (mine.data.length === 0) return <p className={`p-6 text-center text-base text-site-text-2 ${CARD}`}>{t('emptyMine')}</p>;
  return (
    <ul className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
      {mine.data.map((item) => (
        <li key={item.id}>
          <MineCard item={item} />
        </li>
      ))}
    </ul>
  );
}

function MineCard({ item }: { item: ShowcaseMine }) {
  const t = useTranslations('showcase.student');
  const kind = isKind(item.kind) ? item.kind : null;
  // Cùng dạng với thẻ của phòng: ItemActions chỉ cần các trường chung, em là chủ nên chỉ hiện nút xoá.
  const shown: ShowcaseItem = { id: item.id, kind: item.kind, title: item.title, likeCount: item.likeCount, remixCount: item.remixCount, mine: true, status: item.status, createdAt: item.createdAt };
  const status = item.hidden ? 'HIDDEN' : (item.status ?? 'PENDING');
  return (
    <article className={`flex h-full flex-col gap-3 p-4 ${CARD}`}>
      <div className="flex flex-wrap items-center gap-2">
        {kind ? <span className="rounded-full bg-site-cyan-soft px-2.5 py-1 text-xs font-bold text-site-ink">{t(`kind.${kind}`)}</span> : null}
        <span className="rounded-full bg-site-paper px-2.5 py-1 text-xs font-bold text-site-ink">{t(`status.${status}`)}</span>
      </div>
      <h2 className="font-display text-lg font-bold text-site-ink">{item.title}</h2>
      {status === 'HIDDEN' ? <p className="text-sm text-site-text-2">{t('hiddenHint')}</p> : null}
      {status === 'PENDING' ? <p className="text-sm text-site-text-2">{t('pendingHint')}</p> : null}
      <Link href={`/showcase/${item.id}`} className={`inline-flex min-h-11 items-center justify-center rounded-xl bg-site-navy px-4 font-display text-sm font-bold text-white ${FOCUS}`}>
        {t('play')}
        <span className="sr-only"> {item.title}</span>
      </Link>
      <div className="mt-auto">
        <ItemActions item={shown} />
      </div>
    </article>
  );
}
