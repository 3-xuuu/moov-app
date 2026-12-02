'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { ArrowRightIcon } from './icons';
import { claimableCount, useStudentQuests } from './quests';
import { useQuestTitle } from './QuestRow';
import { CARD, FOCUS } from './styles';

/**
 * Thẻ "Nhiệm vụ hôm nay" ở trang chủ (V1-01 cột phải): ba nhiệm vụ đầu với tiến độ, số phần thưởng đang chờ nhận, rương tuần.
 * Không hiện gì khi chưa có dữ liệu hay em chưa có khoá nào (api trả `null`): không hiện số giả.
 */
export function QuestCard() {
  const t = useTranslations('student.quests');
  const questTitle = useQuestTitle();
  const board = useStudentQuests();
  if (!board.data) return null;
  const quests = board.data.quests ?? [];
  const week = board.data.weekChest;
  const waiting = claimableCount(board.data);
  if (quests.length === 0 && !week) return null;

  return (
    <section aria-labelledby="quest-card-title" className={`p-4 lg:p-5 ${CARD}`}>
      <div className="flex items-center gap-2.5">
        <h2 id="quest-card-title" className="min-w-0 flex-1 font-display text-lg font-bold text-site-ink lg:text-xl">
          {t('title')}
        </h2>
        {waiting > 0 ? (
          <span className="num rounded-full bg-site-orange px-2.5 py-0.5 font-display text-sm font-bold text-site-night">
            {t('waiting', { count: waiting })}
          </span>
        ) : null}
      </div>
      <ul className="mt-3 grid grid-cols-1 gap-3">
        {quests.slice(0, 3).map((quest) => {
          const target = quest.target ?? 0;
          const progress = Math.min(quest.progress ?? 0, target);
          const title = questTitle(quest);
          return (
            <li key={quest.key}>
              <div className="flex items-baseline justify-between gap-3 text-[15px]">
                <span className={`min-w-0 font-semibold ${quest.claimed ? 'text-site-muted line-through' : 'text-site-text'}`}>{title}</span>
                <span className="num shrink-0 font-display text-[13px] font-bold text-site-text-2">
                  {progress}/{target}
                </span>
              </div>
              <div className="mt-1.5">
                <ProgressBar done={progress} total={target} label={title} trackClass="h-2.5 bg-site-lift" fillClass={quest.completed ? 'bg-site-green' : 'bg-site-cyan'} />
              </div>
            </li>
          );
        })}
      </ul>
      {week ? (
        <p className="mt-4 flex items-center gap-2 rounded-xl bg-site-reward-soft px-3 py-2 text-sm text-site-orange-ink">
          <img src="/site/chest.webp" alt="" width={28} height={28} className="size-7 shrink-0" />
          <span className="font-semibold">{week.claimed ? t('weekChestClaimed') : t('weekChestDays', { days: week.days ?? 0, required: week.daysRequired ?? 7 })}</span>
        </p>
      ) : null}
      <Link href="/quests" className={`mt-4 inline-flex items-center gap-1.5 rounded-lg font-display text-[15px] font-bold text-site-navy ${FOCUS}`}>
        {t('viewAll')}
        <ArrowRightIcon size={16} stroke={2.5} />
      </Link>
    </section>
  );
}
