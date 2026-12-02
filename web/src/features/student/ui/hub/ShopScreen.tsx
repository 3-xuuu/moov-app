'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { Confetti } from '../fx/Confetti';
import { useStudentMe } from '../useStudentMe';
import { CheckIcon } from './icons';
import { itemImage, SHOP_CATEGORIES, useShop, useShopAction, type ShopCategory, type ShopEntry } from './shop';
import { BTN_ORANGE, CARD, FOCUS, H2 } from './styles';

/**
 * Cửa hàng vật phẩm ảo (Figma V2-04): tiêu năng lượng (kiếm ở nhiệm vụ và rương) để mua trang phục, khung avatar và theme. Máy tính:
 * khung xem trước bên trái, lưới vật phẩm có tab bên phải. Điện thoại: lưới trước, khung xem trước (có nút mua) bên dưới. Tab
 * "Rương" của Figma không làm (plan GĐ2 mục 8, điểm 12). Chưa mua thì chỉ XEM; mua, mặc, bỏ là lệnh riêng của api.
 */
export function ShopScreen() {
  const t = useTranslations('student.shop');
  const me = useStudentMe();
  const shop = useShop();
  const errorText = useErrorMessage();
  const [tab, setTab] = useState<ShopCategory>('OUTFIT');
  const [picked, setPicked] = useState<string | null>(null);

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
  if (shop.isPending) return <ShopSkeleton />;
  if (shop.isError) {
    return (
      <Notice tone="error">
        {errorText(shop.error)}
      </Notice>
    );
  }

  const items = shop.data.items ?? [];
  const inTab = items.filter((item) => item.category === tab);
  // Món đang xem: món vừa bấm nếu còn trong tab, không thì món đầu của tab (đang dùng thì ưu tiên).
  const selected = inTab.find((item) => item.key === picked) ?? inTab.find((item) => item.equipped) ?? inTab[0];
  const balance = shop.data.energyBalance ?? 0;
  const level = shop.data.level ?? 1;

  return (
    <div className="mx-auto flex w-full max-w-[1200px] flex-col gap-5">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <h1 className={H2}>{t('title')}</h1>
        <Balance value={balance} />
      </div>
      <div className="grid grid-cols-1 gap-5 lg:grid-cols-[minmax(0,400px)_minmax(0,1fr)] lg:items-start">
        <div className="lg:sticky lg:top-24">{selected ? <Preview key={selected.key} item={selected} balance={balance} level={level} /> : <EmptyTab />}</div>
        <section className="min-w-0" aria-label={t('catalog')}>
          {/* Điện thoại: ba tab chia đều một hàng, chữ được xuống hai dòng ("Trang phục / Robot"); trước đây chúng xuống hàng và tab thứ ba rớt xuống riêng một hàng. */}
          <div role="group" aria-label={t('categories')} className="grid grid-cols-3 gap-2 sm:flex sm:flex-wrap">
            {SHOP_CATEGORIES.map((category) => (
              <button
                key={category}
                type="button"
                aria-pressed={category === tab}
                onClick={() => setTab(category)}
                className={`min-h-11 touch-manipulation rounded-xl border-b-[3px] px-1.5 py-1 text-center font-display text-[13px] leading-tight font-bold text-balance transition-colors duration-150 sm:px-4 sm:text-[15px] ${FOCUS} ${
                  category === tab ? 'border-site-cyan bg-site-cyan-soft text-site-ink' : 'border-transparent bg-white text-site-text-2 hover:bg-site-paper'
                }`}
              >
                {t(`category.${category}`)}
              </button>
            ))}
          </div>
          <ul className="mt-4 grid grid-cols-2 gap-3 sm:grid-cols-3 xl:grid-cols-4">
            {inTab.map((item) => (
              <ItemCard key={item.key} item={item} level={level} selected={item.key === selected?.key} onPick={() => setPicked(item.key ?? null)} />
            ))}
          </ul>
          {inTab.length === 0 ? <EmptyTab /> : null}
        </section>
      </div>
    </div>
  );
}

function Balance({ value }: { value: number }) {
  const t = useTranslations('student.shop');
  const format = useFormatter();
  return (
    <p className="num flex items-center gap-1.5 font-display text-[17px] font-bold text-site-ink">
      <img src="/site/icon-energy.webp" alt="" width={28} height={28} className="size-7" />
      {format.number(value)}
      <span className="font-semibold text-site-text-2">{t('energy')}</span>
    </p>
  );
}

function useItemText() {
  const t = useTranslations('student.shop');
  return (key: string | undefined) => ({
    name: key && t.has(`items.${key}.name`) ? t(`items.${key}.name`) : (key ?? ''),
    text: key && t.has(`items.${key}.text`) ? t(`items.${key}.text`) : '',
  });
}

function ItemCard({ item, level, selected, onPick }: { item: ShopEntry; level: number; selected: boolean; onPick: () => void }) {
  const t = useTranslations('student.shop');
  // Khoá vì CẤP (cấp của em thấp hơn cấp món đòi): ghi "Mở ở cấp N"; khoá vì huy hiệu thì ghi "Chưa mở".
  const levelLocked = (item.requiredLevel ?? 1) > level;
  const format = useFormatter();
  const text = useItemText()(item.key);
  const image = itemImage(item.key);
  const theme = item.category === 'THEME';
  return (
    <li>
      <button
        type="button"
        aria-pressed={selected}
        onClick={onPick}
        className={`flex h-full w-full touch-manipulation flex-col overflow-hidden rounded-[calc(20px*var(--tenant-radius-scale,1))] border-2 bg-white text-left transition-colors duration-150 ${FOCUS} ${
          selected ? 'border-site-cyan' : 'border-site-lift hover:border-site-line-2'
        }`}
      >
        <span className="relative block aspect-square overflow-hidden bg-site-paper">
          {item.equipped ? (
            <span className="absolute top-2 left-2 rounded-full bg-site-green px-2.5 py-0.5 font-display text-xs font-bold text-white">{t('equipped')}</span>
          ) : null}
          {image ? (
            <img src={image} alt="" width={240} height={240} loading="lazy" className={theme ? 'absolute inset-0 size-full object-cover' : 'absolute inset-[8%] size-[84%] object-contain'} />
          ) : null}
        </span>
        <span className="flex flex-1 flex-col gap-1 p-3">
          <span className="font-display text-[15px] leading-tight font-bold text-site-ink">{text.name}</span>
          <span className="num mt-auto flex items-center gap-1 text-sm font-semibold text-site-text-2">
            {item.owned ? (
              <>
                <CheckIcon size={14} />
                {t('owned')}
              </>
            ) : item.locked ? (
              levelLocked ? t('unlocksAt', { level: item.requiredLevel ?? 1 }) : t('locked')
            ) : (
              <>
                <img src="/site/icon-energy.webp" alt="" width={20} height={20} className="size-5" />
                {format.number(item.price ?? 0)}
              </>
            )}
          </span>
        </span>
      </button>
    </li>
  );
}

function Preview({ item, balance, level }: { item: ShopEntry; balance: number; level: number }) {
  const t = useTranslations('student.shop');
  const tb = useTranslations('student.badges');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const action = useShopAction();
  const text = useItemText()(item.key);
  const image = itemImage(item.key);
  const key = item.key;
  const price = item.price ?? 0;
  const missing = Math.max(0, price - balance);
  const theme = item.category === 'THEME';
  const run = (kind: 'buy' | 'equip' | 'unequip') => key && action.mutate({ kind, key });

  let control;
  if (item.owned) {
    control = (
      <button type="button" disabled={action.isPending} onClick={() => run(item.equipped ? 'unequip' : 'equip')} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
        {item.equipped ? t('unequip') : t('equip')}
      </button>
    );
  } else if (item.locked && (item.requiredLevel ?? 1) > level) {
    control = (
      <p className="rounded-2xl bg-white/10 px-4 py-3 text-center text-[15px] text-site-sky-text">{t('needsLevel', { level: item.requiredLevel ?? 1, current: level })}</p>
    );
  } else if (item.locked) {
    control = (
      <p className="rounded-2xl bg-white/10 px-4 py-3 text-center text-[15px] text-site-sky-text">
        {t('needsBadge', { badge: item.requiredBadge && tb.has(`${item.requiredBadge}.name`) ? tb(`${item.requiredBadge}.name`) : (item.requiredBadge ?? '') })}
      </p>
    );
  } else {
    control = (
      <>
        <button type="button" disabled={action.isPending || missing > 0} onClick={() => run('buy')} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
          {t('buy')} ·
          <img src="/site/icon-energy.webp" alt="" width={28} height={28} className="size-7" />
          <span className="num">{format.number(price)}</span>
        </button>
        {missing > 0 ? <p className="mt-3 text-center text-sm text-site-sky-text">{t('missing', { count: format.number(missing) })}</p> : null}
      </>
    );
  }

  return (
    // Điện thoại: khung gọn nằm trên lưới (ảnh nhỏ bên trái, tên và nút Mua bên phải) để nút luôn thấy sau khi chọn món. Máy tính: khung cao bên trái.
    <section aria-labelledby="shop-preview" className="relative rounded-[calc(28px*var(--tenant-radius-scale,1))] border-[3px] border-site-sky-text/30 bg-site-navy p-4 text-white lg:p-5">
      {/* Pháo giấy khi vừa mua xong (kèm tiếng xu ở `useShopAction`); mặc hay bỏ ra thì không. */}
      {action.isSuccess && action.variables?.kind === 'buy' ? <Confetti count={24} spread={160} className="top-1/4 left-1/2 z-10" /> : null}
      <p className="hidden font-display text-sm font-semibold text-site-sky-text lg:block">{t('preview')}</p>
      <div className="grid grid-cols-[104px_minmax(0,1fr)] gap-4 lg:mt-3 lg:block">
        <div className={`flex items-center justify-center overflow-hidden rounded-2xl bg-site-navy-deep ${theme ? 'aspect-video lg:w-full' : 'h-[130px] lg:h-[340px]'}`}>
          {image ? <img src={image} alt="" width={320} height={340} className={theme ? 'size-full object-cover' : 'max-h-full max-w-full object-contain p-1.5 lg:p-3'} /> : null}
        </div>
        <div className="min-w-0">
          <h2 id="shop-preview" className="font-display text-xl font-bold lg:mt-4 lg:text-2xl">
            {text.name}
          </h2>
          {text.text ? <p className="mt-1 text-sm text-site-sky-text lg:text-[15px]">{text.text}</p> : null}
        </div>
      </div>
      <div className="mt-4 lg:mt-5">{control}</div>
      {action.isError ? (
        <p role="alert" className="mt-3 rounded-xl bg-white px-3 py-2 text-sm text-site-red-ink">
          {errorText(action.error)}
        </p>
      ) : null}
      <p className="num mt-4 text-center text-sm text-site-sky-text">{t('balance', { count: format.number(balance) })}</p>
    </section>
  );
}

function EmptyTab() {
  const t = useTranslations('student.shop');
  return <p className={`p-6 text-center text-site-text-2 ${CARD}`}>{t('empty')}</p>;
}

function ShopSkeleton() {
  return (
    <div aria-hidden="true" className="grid grid-cols-1 gap-5 lg:grid-cols-[400px_1fr]">
      <div className="h-96 animate-pulse rounded-[calc(28px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none" />
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
        {[0, 1, 2, 3, 4, 5].map((index) => (
          <div key={index} className="h-48 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none" />
        ))}
      </div>
    </div>
  );
}
