'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { CheckIcon } from './icons';
import { useStudentBrand } from '../brandContext';
import { questHref, useClaim, type QuestView } from './quests';
import { BTN_NAVY, FOCUS } from './styles';

const ICONS: Record<string, string> = {
  LESSONS_DONE: '/site/icon-school.webp',
  CORRECT_STREAK: '/site/icon-star.webp',
  REVIEW_WRONG_WORDS: '/site/icon-vocab.webp',
  SPEAKING: '/site/icon-coin.webp',
};

/** Tên nhiệm vụ theo loại: số cần làm và ngưỡng điểm nằm ở dữ liệu của api, chữ ở i18n. */
export function useQuestTitle() {
  const t = useTranslations('student.quests');
  return (quest: QuestView) => t(`kind.${quest.kind ?? 'LESSONS_DONE'}`, { count: quest.target ?? 0, pct: quest.thresholdPct ?? 0 });
}

/**
 * Một nhiệm vụ (V2-01): hình, tên, thanh tiến độ, thưởng năng lượng, và một nút theo trạng thái: Nhận (đã đủ), Đã nhận, Đi làm.
 * Nhận thưởng là thao tác riêng của api; bấm lại là an toàn (`alreadyClaimed`).
 */
export function QuestRow({ quest }: { quest: QuestView }) {
  const t = useTranslations('student.quests');
  const title = useQuestTitle()(quest);
  const errorText = useErrorMessage();
  const claim = useClaim();
  const target = quest.target ?? 0;
  const progress = Math.min(quest.progress ?? 0, target);
  const { hidden } = useStudentBrand().layout.menu;
  const href = questHref(quest.kind, hidden.includes('vocab'), hidden.includes('practice'));
  const key = quest.key;

  let action;
  if (quest.claimed) {
    action = (
      <span className="inline-flex h-11 items-center gap-1.5 rounded-xl bg-site-paper px-4 font-display text-[15px] font-bold text-site-muted">
        <CheckIcon size={16} />
        {t('claimed')}
      </span>
    );
  } else if (quest.completed && key) {
    action = (
      <button
        type="button"
        disabled={claim.isPending}
        onClick={() => claim.mutate({ kind: 'quest', key })}
        className={`${BTN_NAVY} h-11 rounded-xl text-[15px] disabled:opacity-60`}
      >
        {t('claim')}
      </button>
    );
  } else if (href) {
    action = (
      <Link href={href} className={`inline-flex h-11 items-center rounded-xl border-2 border-site-lift px-4 font-display text-[15px] font-bold text-site-navy hover:bg-site-paper ${FOCUS}`}>
        {t('go')}
      </Link>
    );
  } else {
    action = null;
  }

  return (
    <li className="rounded-2xl border-2 border-site-lift bg-white p-3.5 lg:p-4">
      <div className="flex items-center gap-3 lg:gap-4">
        <img src={ICONS[quest.kind ?? ''] ?? ICONS.LESSONS_DONE} alt="" width={48} height={48} className="size-12 shrink-0" />
        <div className="min-w-0 flex-1">
          <p className="font-display text-base leading-snug font-bold text-site-ink lg:text-[17px]">{title}</p>
          <div className="mt-2 flex items-center gap-3">
            <ProgressBar
              done={progress}
              total={target}
              label={title}
              trackClass="h-3 bg-site-lift"
              fillClass={quest.completed ? 'bg-site-green' : 'bg-site-cyan'}
            />
            <span className="num shrink-0 font-display text-[13px] font-bold text-site-text-2">
              {progress}/{target}
            </span>
          </div>
        </div>
        <span className="hidden shrink-0 items-center gap-1 font-display text-[17px] font-bold text-site-ink sm:flex">
          <img src="/site/icon-energy.webp" alt="" width={28} height={28} className="size-7" />
          <span className="num">+{quest.rewardEnergy ?? 0}</span>
          <span className="sr-only">{t('energy')}</span>
        </span>
        {action ? <div className="shrink-0">{action}</div> : null}
      </div>
      <p className="num mt-2 flex items-center gap-1 font-display text-sm font-bold text-site-ink sm:hidden">
        <img src="/site/icon-energy.webp" alt="" width={20} height={20} className="size-5" />+{quest.rewardEnergy ?? 0} <span className="font-semibold text-site-text-2">{t('energy')}</span>
      </p>
      {claim.isError ? (
        <p role="alert" className="mt-2 text-sm text-site-red-ink">
          {errorText(claim.error)}
        </p>
      ) : null}
    </li>
  );
}
