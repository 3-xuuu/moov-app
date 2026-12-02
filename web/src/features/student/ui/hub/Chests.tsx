'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { CheckIcon } from './icons';
import { useClaim, type ModuleChest, type WeekChest } from './quests';
import { BTN_ORANGE, CARD } from './styles';

/**
 * Rương tuần (V2-01): học đủ N ngày trong tuần thì mở. Nền navy phẳng, nút cam. Rương của tuần trước còn nhận được hết tuần
 * này, nên nút gửi kèm `weekStart` (api nhận lại tuần đã nhận mà không báo "chưa đủ ngày").
 */
export function WeekChestCard({ chest }: { chest: WeekChest }) {
  const t = useTranslations('student.quests');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const claim = useClaim();
  const days = chest.days ?? 0;
  const required = chest.daysRequired ?? 7;
  const weekStart = chest.weekStart;

  return (
    <section aria-labelledby="week-chest-title" className="rounded-[calc(22px*var(--tenant-radius-scale,1))] border-[3px] border-site-sky-text/30 bg-site-navy p-5 text-white">
      <div className="flex items-start gap-3">
        <div className="min-w-0 flex-1">
          <h2 id="week-chest-title" className="font-display text-[17px] font-bold">
            {t('weekChest')}
          </h2>
          <p className="mt-1 font-display text-[22px] leading-tight font-bold">{t('weekChestGoal', { count: required })}</p>
        </div>
        <img src="/site/chest.webp" alt="" width={112} height={112} className="size-24 shrink-0 lg:size-28" />
      </div>
      <div className="mt-4 flex items-center justify-between font-display text-sm font-bold">
        <span className="num">{t('weekChestDays', { days, required })}</span>
        <span className="num flex items-center gap-1 text-site-reward-light">
          <img src="/site/icon-energy.webp" alt="" width={20} height={20} className="size-5" />+{format.number(chest.energy ?? 0)}
        </span>
      </div>
      <div className="mt-2">
        <ProgressBar done={Math.min(days, required)} total={required} label={t('weekChest')} trackClass="h-3 bg-white/20" fillClass="bg-site-reward-light" />
      </div>
      {chest.claimed ? (
        <p className="mt-4 flex h-12 items-center justify-center gap-2 rounded-2xl bg-white/10 font-display font-bold">
          <CheckIcon size={18} />
          {t('claimed')}
        </p>
      ) : chest.claimable && weekStart ? (
        <button type="button" disabled={claim.isPending} onClick={() => claim.mutate({ kind: 'week', weekStart })} className={`${BTN_ORANGE} mt-4 w-full disabled:opacity-60`}>
          {t('openChest')}
        </button>
      ) : (
        <p className="mt-4 text-center text-sm text-site-sky-text">{t('weekChestLocked', { count: Math.max(0, required - days) })}</p>
      )}
      {claim.isError ? (
        <p role="alert" className="mt-3 rounded-xl bg-white px-3 py-2 text-sm text-site-red-ink">
          {errorText(claim.error)}
        </p>
      ) : null}
    </section>
  );
}

/** Rương chặng chưa nhận. Rương không hết hạn: em làm xong chặng nhờ đề thi, hay đóng màn hoàn thành bài, vẫn nhận được ở đây. */
export function ModuleChestList({ chests }: { chests: ModuleChest[] }) {
  const t = useTranslations('student.quests');
  if (chests.length === 0) return null;
  return (
    <section aria-labelledby="module-chests-title" className={`p-4 lg:p-5 ${CARD}`}>
      <h2 id="module-chests-title" className="font-display text-[17px] font-bold text-site-ink">
        {t('moduleChests')}
      </h2>
      <ul className="mt-3 grid grid-cols-1 gap-2.5">
        {chests.map((chest, index) => (
          <ModuleChestRow key={chest.moduleId} chest={chest} index={index} />
        ))}
      </ul>
    </section>
  );
}

function ModuleChestRow({ chest, index }: { chest: ModuleChest; index: number }) {
  const t = useTranslations('student.quests');
  const errorText = useErrorMessage();
  const claim = useClaim();
  const moduleId = chest.moduleId;
  return (
    <li className="rounded-2xl bg-site-reward-soft p-3">
      <div className="flex items-center gap-3">
        <img src="/site/chest.webp" alt="" width={48} height={48} className="size-12 shrink-0" />
        <div className="min-w-0 flex-1">
          <p className="font-display font-bold text-site-ink">{t('moduleChest', { n: index + 1 })}</p>
          <p className="num flex items-center gap-1 font-display text-sm font-bold text-site-orange-ink">
            <img src="/site/icon-energy.webp" alt="" width={18} height={18} className="size-[18px]" />+{chest.energy ?? 0} <span className="sr-only">{t('energy')}</span>
          </p>
        </div>
        {moduleId ? (
          <button type="button" disabled={claim.isPending} onClick={() => claim.mutate({ kind: 'module', moduleId })} className={`${BTN_ORANGE} h-11 rounded-xl px-5 text-[15px] disabled:opacity-60`}>
            {t('openChest')}
          </button>
        ) : null}
      </div>
      {claim.isError ? (
        <p role="alert" className="mt-2 text-sm text-site-red-ink">
          {errorText(claim.error)}
        </p>
      ) : null}
    </li>
  );
}
