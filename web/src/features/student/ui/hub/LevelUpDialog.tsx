'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { Confetti } from '../fx/Confetti';
import { sfx } from '../fx/sfx';
import { useStudentBrand } from '../brandContext';
import { useStudentMe } from '../useStudentMe';
import { levelBand, levelSeenKey, newlyUnlocked } from './level';
import { itemImage, SHOP_KEY, useShop, type ShopEntry } from './shop';
import { useStudentProgress } from './queries';
import { BTN_ORANGE } from './styles';

function readSeen(key: string): number | null {
  try {
    const raw = window.localStorage.getItem(key);
    const value = raw === null ? NaN : Number(raw);
    return Number.isInteger(value) && value >= 1 ? value : null;
  } catch {
    return null;
  }
}

function writeSeen(key: string, level: number) {
  try {
    window.localStorage.setItem(key, String(level));
  } catch {
    // localStorage bị chặn: bỏ qua, lần sau chỉ không nhớ.
  }
}

/**
 * Hộp chúc mừng lên cấp (C6): khi cấp từ `/progress` cao hơn cấp em thấy lần trước (nhớ ở localStorage theo trung tâm và học sinh), hiện cấp mới, danh hiệu và các món vừa mở ở cửa hàng. Lần đầu mở app
 * (chưa nhớ cấp nào) chỉ ghi nhận, không chúc mừng: em đang ở cấp hiện tại chứ chưa "vừa lên". Nằm ở khung các màn chính nên hiện ở bất kỳ màn nào em vừa xong bài.
 */
export function LevelUpDialog({ slug }: { slug: string }) {
  const shopHidden = useStudentBrand().layout.menu.hidden.includes('shop');
  const t = useTranslations('student.levelUp');
  const tTitle = useTranslations('student.levelTitle');
  const tItems = useTranslations('student.shop');
  const me = useStudentMe();
  const progress = useStudentProgress();
  const dialog = useRef<HTMLDialogElement>(null);
  const [closedAt, setClosedAt] = useState(0);
  const studentId = me.data?.student?.id;
  const level = progress.data?.level;
  const key = studentId ? levelSeenKey(slug, studentId) : null;
  // Chỉ đọc localStorage khi đã có tiến độ (tải ở trình duyệt sau hydrate), nên không lệch với lượt render ở server.
  const seen = key && level ? readSeen(key) : null;

  useEffect(() => {
    if (!key || !level) return;
    // Lần đầu (chưa nhớ cấp nào) hay cấp tụt (đổi trung tâm, dữ liệu bị xoá): ghi nhận cấp hiện tại, không chúc mừng.
    if (seen === null || level < seen) writeSeen(key, level);
  }, [key, level, seen]);

  const show = seen !== null && level !== undefined && level > seen && closedAt < level;
  // Danh mục cửa hàng chỉ tải khi hộp sắp hiện (không tải ở mọi trang), và luôn tải mới: cờ `locked` trong bản cache có thể còn theo cấp cũ.
  const shop = useShop({ enabled: show, fresh: true });
  const queryClient = useQueryClient();
  // Cấp tăng thì màn Cửa hàng (nếu đang mở) cũng phải thấy món vừa mở.
  useEffect(() => {
    if (level) void queryClient.invalidateQueries({ queryKey: SHOP_KEY });
  }, [level, queryClient]);
  useEffect(() => {
    const element = dialog.current;
    if (show && element && !element.open) {
      element.showModal();
      sfx.reward();
    }
  }, [show]);

  function close() {
    if (key && level) writeSeen(key, level);
    dialog.current?.close();
    setClosedAt(level ?? 0);
  }

  const state = show ? { level, from: seen } : null;
  if (!state) return null;
  const catalogReady = shop.isSuccess && !shop.isFetching;
  const unlocked: ShopEntry[] = catalogReady ? newlyUnlocked(shop.data.items ?? [], state.from, state.level) : [];
  return (
    <dialog ref={dialog} onClose={close} aria-labelledby="level-up-title" className="m-auto w-[min(92vw,420px)] rounded-[calc(28px*var(--tenant-radius-scale,1))] border-[3px] border-site-sky-text/30 bg-site-navy p-6 text-center text-white backdrop:bg-black/60">
      <div className="relative">
        <Confetti count={24} spread={170} className="top-10 left-1/2" />
        <img src="/site/icon-star.webp" alt="" width={96} height={96} className="mx-auto size-24" />
        <h2 id="level-up-title" className="mt-2 font-display text-2xl font-bold">
          {t('title', { level: state.level })}
        </h2>
        <p className="mt-1 text-[15px] text-site-sky-text">{tTitle(levelBand(state.level))}</p>
      </div>
      {unlocked.length > 0 ? (
        <section className="mt-5 text-left" aria-label={t('unlocked')}>
          <p className="mb-2 font-display text-sm font-bold text-site-sky-text">{t('unlocked')}</p>
          <ul className="flex flex-col gap-2">
            {unlocked.map((item) => {
              const image = itemImage(item.key);
              const name = item.key && tItems.has(`items.${item.key}.name`) ? tItems(`items.${item.key}.name`) : (item.key ?? '');
              return (
                <li key={item.key} className="flex items-center gap-3 rounded-2xl bg-white/10 px-3 py-2">
                  {image ? <img src={image} alt="" width={44} height={44} className="size-11 object-contain" /> : null}
                  <span className="font-display text-[15px] font-bold">{name}</span>
                </li>
              );
            })}
          </ul>
        </section>
      ) : null}
      <div className="mt-6 flex flex-col gap-2">
        {unlocked.length > 0 && !shopHidden ? (
          <Link href="/shop" onClick={close} className={`${BTN_ORANGE} w-full`}>
            {t('toShop')}
          </Link>
        ) : null}
        <button type="button" onClick={close} className="min-h-11 rounded-2xl px-4 font-display text-[15px] font-bold text-site-sky-text hover:bg-white/10 focus-visible:outline-2 focus-visible:outline-white">
          {t('close')}
        </button>
      </div>
    </dialog>
  );
}
