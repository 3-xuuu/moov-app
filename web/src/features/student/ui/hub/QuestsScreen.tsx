'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { ModuleChestList, WeekChestCard } from './Chests';
import { useStudentMe } from '../useStudentMe';
import { useStudentQuests } from './quests';
import { QuestRow } from './QuestRow';
import { BTN_ORANGE, CARD, FOCUS } from './styles';
import { useStudentBrand } from '../brandContext';

/**
 * Nhiệm vụ hằng ngày và rương (Figma V2-01). Figma vẽ một hộp thoại phủ bản đồ; app làm thành trang riêng có đường dẫn
 * (`/quests`) để nút Back, tab và thông báo mở thẳng được. Máy tính: danh sách nhiệm vụ bên trái, rương tuần và rương chặng
 * bên phải. Điện thoại: một cột theo thứ tự đó.
 */
export function QuestsScreen() {
  const t = useTranslations('student.quests');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const me = useStudentMe();
  const board = useStudentQuests();
  const shopHidden = useStudentBrand().layout.menu.hidden.includes('shop');

  // Chưa đăng nhập thì truy vấn nhiệm vụ không chạy (`enabled: false`) và mãi ở trạng thái `isPending`: phải xét đăng nhập TRƯỚC,
  // nếu không em mở link `/quests` đã lưu lúc hết phiên sẽ thấy khung xám nhấp nháy mãi.
  if (me.isPending) return <QuestsSkeleton />;
  if (!me.data) {
    return (
      <div className={`mx-auto mt-6 max-w-xl p-6 text-center ${CARD}`}>
        <p className="text-base text-site-text-2">{t('signedOut')}</p>
        <Link href="/" className={`${BTN_ORANGE} mt-4`}>
          {t('signIn')}
        </Link>
      </div>
    );
  }
  if (board.isPending) return <QuestsSkeleton />;
  if (board.isError) return <Notice tone="error">{errorText(board.error)}</Notice>;
  if (!board.data) {
    return (
      <div className={`mx-auto mt-6 flex max-w-xl flex-col items-center gap-4 p-8 text-center ${CARD}`}>
        <img src="/site/mascot-empty.webp" alt="" width={160} height={160} className="size-40" />
        <h1 className="sr-only">{t('title')}</h1>
        <h2 className="font-display text-2xl font-bold text-site-ink">{t('empty.title')}</h2>
        <p className="text-site-text-2">{t('empty.text')}</p>
        <Link href="/activate" className={BTN_ORANGE}>
          {t('empty.action')}
        </Link>
      </div>
    );
  }

  const data = board.data;
  const quests = data.quests ?? [];
  const done = quests.filter((quest) => quest.completed).length;
  const resets = data.resetsAt ? format.dateTime(new Date(data.resetsAt), { hour: '2-digit', minute: '2-digit' }) : null;

  return (
    <div className="grid grid-cols-1 gap-5 lg:grid-cols-[minmax(0,1fr)_minmax(320px,380px)] lg:gap-6">
      <section aria-labelledby="quests-title" className="min-w-0">
        <div className="flex flex-wrap items-end justify-between gap-x-4 gap-y-1">
          <h1 id="quests-title" className="font-display text-[28px] leading-tight font-bold text-site-ink lg:text-[34px]">
            {t('title')}
          </h1>
          <p className="num flex items-center gap-1.5 font-display text-[17px] font-bold text-site-ink">
            <img src="/site/icon-energy.webp" alt="" width={28} height={28} className="size-7" />
            {format.number(data.energyBalance ?? 0)}
            <span className="font-semibold text-site-text-2">{t('energy')}</span>
            {shopHidden ? null : (
              <Link href="/shop" className={`ml-2 inline-flex h-11 items-center rounded-lg border-2 border-site-lift px-3 text-sm font-bold text-site-navy hover:bg-site-paper ${FOCUS}`}>
                {t('shop')}
              </Link>
            )}
          </p>
        </div>
        <p className="mt-1 text-[15px] text-site-text-2">
          {quests.length > 0 ? t('summary', { done, total: quests.length }) : t('none')}
          {resets ? ` · ${t('resets', { time: resets })}` : ''}
        </p>
        {quests.length > 0 ? (
          <ul className="mt-4 grid grid-cols-1 gap-3">
            {quests.map((quest) => (
              <QuestRow key={quest.key} quest={quest} />
            ))}
          </ul>
        ) : null}
      </section>
      <aside className="grid content-start gap-4" aria-label={t('chests')}>
        {data.weekChest ? <WeekChestCard chest={data.weekChest} /> : null}
        <ModuleChestList chests={data.moduleChests ?? []} />
      </aside>
    </div>
  );
}

function QuestsSkeleton() {
  return (
    <div aria-hidden="true" className="grid grid-cols-1 gap-5 lg:grid-cols-[minmax(0,1fr)_380px]">
      <div className="grid content-start gap-3">
        <div className="h-10 w-64 animate-pulse rounded-xl bg-site-lift motion-reduce:animate-none" />
        <div className="h-24 animate-pulse rounded-2xl bg-site-lift motion-reduce:animate-none" />
        <div className="h-24 animate-pulse rounded-2xl bg-site-lift motion-reduce:animate-none" />
      </div>
      <div className="hidden h-64 animate-pulse rounded-[calc(22px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none lg:block" />
    </div>
  );
}
