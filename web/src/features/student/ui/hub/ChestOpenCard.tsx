'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { CheckIcon } from './icons';
import { useClaim } from './quests';
import { BTN_ORANGE } from './styles';

/**
 * Rương chặng ở màn hoàn thành bài (V1-14): làm xong chặng thì có rương, nhận bằng một nút. Nhận là thao tác riêng của api và
 * bấm lại không cộng lần hai; em đóng màn mà chưa nhận thì rương còn ở `/quests` (rương chặng không hết hạn).
 */
export function ChestOpenCard({ moduleId, energy }: { moduleId: string; energy: number }) {
  const t = useTranslations('student.quests');
  const errorText = useErrorMessage();
  const claim = useClaim();
  const gained = claim.data ? (claim.data.alreadyClaimed ? 0 : (claim.data.energyGained ?? energy)) : null;

  return (
    <div className="mt-5 rounded-2xl border-2 border-site-reward bg-site-reward-soft p-4">
      <div className="flex flex-wrap items-center gap-3">
        <img src="/site/chest.webp" alt="" width={64} height={64} className="size-16 shrink-0" />
        <div className="min-w-32 flex-1">
          <p className="font-display text-lg font-bold text-site-ink">{t('chapterDone')}</p>
          <p className="num flex items-center gap-1 font-display text-[15px] font-bold text-site-orange-ink">
            <img src="/site/icon-energy.webp" alt="" width={20} height={20} className="size-5" />+{energy} {t('energy')}
          </p>
        </div>
        {claim.isSuccess ? (
          <p role="status" className="flex h-12 items-center gap-1.5 font-display font-bold text-site-green">
            <CheckIcon size={18} />
            {gained ? t('gained', { count: gained }) : t('claimed')}
          </p>
        ) : (
          <button type="button" disabled={claim.isPending} onClick={() => claim.mutate({ kind: 'module', moduleId })} className={`${BTN_ORANGE} h-12 px-5 text-base disabled:opacity-60`}>
            {t('openChest')}
          </button>
        )}
      </div>
      {claim.isError ? (
        <p role="alert" className="mt-2 text-sm text-site-red-ink">
          {errorText(claim.error)}
        </p>
      ) : null}
    </div>
  );
}
