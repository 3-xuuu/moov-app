'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useEffect } from 'react';
import { Confetti } from '../fx/Confetti';
import { sfx } from '../fx/sfx';
import { AvatarFace } from '../hub/AvatarFace';
import { lookProps } from '../hub/avatars';
import { BTN_ORANGE, CARD, FOCUS } from '../hub/styles';
import { useTierName } from './ArenaShell';
import {
  tierProgress,
  tierStep,
  useArenaBoard,
  useArenaLobby,
  useRefreshArenaWhen,
  type ArenaResultRow,
  type ArenaSnapshot,
  type ArenaTier,
} from './arena';
import { initialOf } from './MatchParts';

type Outcome = 'WIN' | 'DRAW' | 'LOSS' | 'NO_CONTEST';

/**
 * Kết thúc trận (Figma V2-13): kết quả của em, phần thưởng thật (điểm hạng, năng lượng; chỉ có sau khi api lưu xong, nên có trạng thái "đang lưu"), thanh lên bậc và
 * bảng tuần. Trận giao hữu (thách đấu bằng mã) và trận không có ai ghi điểm nói rõ vì sao không có điểm hạng hay thưởng. Tin nào cũng đến từ api: web không tự tính điểm.
 */
export function ResultStage({ snapshot, previousTier }: { snapshot: ArenaSnapshot; previousTier: ArenaTier | undefined }) {
  const t = useTranslations('student.arena');
  const format = useFormatter();
  const tierName = useTierName();
  const result = snapshot.result;
  const rows = [...(result?.rows ?? [])].sort((a, b) => (a.placement ?? 0) - (b.placement ?? 0));
  const me = rows.find((row) => row.me);
  const saved = result?.saved === true;
  const ranked = result?.ranked !== false;
  const noContest = result?.noContest === true;
  const saveFailed = result?.saveFailed === true;
  const group = snapshot.mode === 'GROUP';
  const outcome: Outcome = noContest ? 'NO_CONTEST' : me?.result === 'WIN' ? 'WIN' : me?.result === 'DRAW' ? 'DRAW' : 'LOSS';

  useRefreshArenaWhen(saved);
  const lobby = useArenaLobby();
  const board = useArenaBoard(true);

  useEffect(() => {
    if (outcome === 'WIN') sfx.complete();
    else if (outcome === 'LOSS') sfx.done();
  }, [outcome]);

  const rating = lobby.data?.me?.rating;
  const progress = rating === undefined ? null : tierProgress(rating, lobby.data?.tierPoints ?? 1);
  const tierUp = saved && ranked && !noContest && me?.tier && previousTier ? tierStep(me.tier) > tierStep(previousTier) : false;
  const title = group && !noContest && outcome !== 'WIN' ? t('resultPlace', { place: me?.placement ?? 0, total: rows.length }) : t(`result.${outcome}`);
  const mascot = outcome === 'WIN' ? 'mascot-celebrate' : outcome === 'LOSS' ? 'mascot-sad' : outcome === 'DRAW' ? 'mascot-hint' : 'mascot-empty';

  return (
    <main className="mx-auto grid w-full max-w-[1200px] flex-1 content-center gap-5 px-4 py-8 sm:px-7 lg:grid-cols-[minmax(0,1fr)_minmax(0,420px)]">
      <section className={`relative flex flex-col items-center gap-4 p-5 pt-10 text-center text-site-ink sm:p-8 sm:pt-12 ${CARD}`}>
        <h1
          className={`absolute -top-5 left-1/2 -translate-x-1/2 rounded-full px-8 py-2.5 font-display text-xl font-bold whitespace-nowrap shadow-[0_4px_0_rgb(0_0_0/0.2)] sm:text-2xl ${
            outcome === 'WIN' ? 'bg-site-green text-white' : 'bg-site-navy text-white'
          }`}
        >
          {title}
        </h1>
        <div className="relative">
          <img src={`/site/${mascot}.webp`} alt="" width={200} height={200} className="size-36 object-contain sm:size-48" />
          {outcome === 'WIN' ? <Confetti count={26} spread={170} className="top-1/2 left-1/2" /> : null}
        </div>

        {group ? (
          <ol className="flex w-full max-w-md flex-col gap-2 text-left">
            {rows.map((row) => (
              <ResultRow key={row.nickname} row={row} total={snapshot.totalQuestions ?? 0} />
            ))}
          </ol>
        ) : (
          <div className="flex w-full items-center justify-center gap-3 sm:gap-6">
            {rows.map((row, index) => (
              <div key={row.nickname} className="flex min-w-0 items-center gap-3 sm:gap-6">
                {index > 0 ? (
                  <span aria-hidden="true" className="font-display text-3xl font-bold text-site-muted">
                    –
                  </span>
                ) : null}
                <div className={`flex min-w-0 flex-col items-center gap-1 ${row.me ? '' : 'opacity-80'}`}>
                  <AvatarFace size={56} initial={initialOf(row.nickname)} {...lookProps(row.look)} borderClass={row.me ? 'border-site-navy' : 'border-site-orange'} />
                  <p className="max-w-[9rem] truncate font-display text-sm font-bold">{row.nickname}</p>
                  <p className="num font-display text-4xl font-bold sm:text-5xl">{format.number(row.score ?? 0)}</p>
                  <p className="text-sm text-site-text-2">{t('correctOf', { correct: row.correctCount ?? 0, total: snapshot.totalQuestions ?? 0 })}</p>
                </div>
              </div>
            ))}
          </div>
        )}

        {noContest ? (
          <p className="max-w-md rounded-2xl bg-site-paper-2 px-4 py-3 text-[15px] text-site-text-2">{t('noContestNote')}</p>
        ) : saveFailed ? (
          <p role="alert" className="max-w-md rounded-2xl bg-site-red-soft px-4 py-3 text-[15px] font-semibold text-site-red-ink">
            {t('saveFailedNote')}
          </p>
        ) : !ranked ? (
          <p className="max-w-md rounded-2xl bg-site-paper-2 px-4 py-3 text-[15px] text-site-text-2">{t('friendlyNote')}</p>
        ) : saved ? (
          <div className="flex flex-wrap justify-center gap-3">
            {(me?.energy ?? 0) > 0 ? (
              <span className="inline-flex h-11 items-center gap-2 rounded-full bg-site-reward-soft px-4 font-display text-lg font-bold text-site-orange-ink">
                <img src="/site/icon-energy.webp" alt="" width={32} height={32} className="size-8" />
                {t('energyGained', { count: me?.energy ?? 0 })}
              </span>
            ) : null}
            <span className="inline-flex h-11 items-center gap-2 rounded-full bg-site-cyan-soft px-4 font-display text-lg font-bold text-site-ink">
              <img src="/site/badge-trophy.webp" alt="" width={32} height={32} className="size-8" />
              {signed(me?.ratingDelta ?? 0, format.number)} {t('ratingPoints')}
            </span>
          </div>
        ) : (
          <p role="status" aria-busy="true" className="rounded-full bg-site-paper-2 px-4 py-2.5 font-display text-base font-semibold text-site-text-2">
            {t('saving')}
          </p>
        )}

        {saved && ranked && !noContest && progress ? (
          <div className="w-full max-w-md text-left">
            <div className="mb-2 flex items-center justify-between gap-2 font-display text-sm font-bold">
              <span>{tierName(progress.tier)}</span>
              <span className="num text-site-text-2">
                {format.number(rating ?? 0)}
              </span>
              <span>{progress.next ? tierName(progress.next) : t('topTierShort')}</span>
            </div>
            <div
              role="progressbar"
              aria-label={t('tierProgress')}
              aria-valuemin={0}
              aria-valuemax={progress.width}
              aria-valuenow={progress.into}
              className="h-4 w-full overflow-hidden rounded-full bg-site-lift"
            >
              <div className="h-full rounded-full bg-site-orange" style={{ width: `${Math.min(100, Math.round((progress.into / progress.width) * 100))}%` }} />
            </div>
          </div>
        ) : null}
        {tierUp && me?.tier ? (
          <p role="status" className="font-display text-base font-bold text-site-green">
            {t('tierUp', { tier: tierName(me.tier) })}
          </p>
        ) : null}

        <div className="mt-2 flex flex-wrap justify-center gap-3">
          {ranked && !noContest && !saveFailed ? (
            saved ? (
              <Link href="/arena?again=1" className={BTN_ORANGE}>
                {t('again')}
              </Link>
            ) : (
              <span aria-disabled="true" className={`${BTN_ORANGE} opacity-60`}>
                {t('again')}
              </span>
            )
          ) : null}
          <Link
            href="/arena"
            className={`inline-flex h-14 items-center justify-center rounded-2xl border-2 border-site-lift bg-white px-7 font-display text-lg font-bold text-site-ink shadow-[0_4px_0_var(--site-lift)] transition-transform duration-[120ms] active:translate-y-0.5 motion-reduce:transition-none ${FOCUS}`}
          >
            {t('toLobby')}
          </Link>
        </div>
      </section>

      {board.data?.enabled === false ? null : (
        <section aria-label={t('boardWeekTitle')} className={`self-start p-5 text-site-ink ${CARD}`}>
          <h2 className="font-display text-lg font-bold">{t('boardWeekTitle')}</h2>
          <p className="mt-0.5 mb-3 text-sm text-site-text-2">{t('boardSub.week')}</p>
          {board.isPending ? (
            <div aria-busy="true" className="h-48 animate-pulse rounded-2xl bg-site-paper-2 motion-reduce:animate-none" />
          ) : (board.data?.entries ?? []).length === 0 ? (
            <p className="text-[15px] text-site-text-2">{t('boardEmpty.week')}</p>
          ) : (
            <ol className="flex flex-col gap-1.5">
              {(board.data?.entries ?? []).slice(0, 8).map((entry) => (
                <li key={`${entry.rank}-${entry.nickname}`} className={`flex items-center gap-3 rounded-xl px-3 py-2 ${entry.me ? 'bg-site-cyan-soft' : ''}`}>
                  <span className="num w-6 shrink-0 text-center font-display text-base font-bold">{entry.rank}</span>
                  <AvatarFace size={32} initial={initialOf(entry.nickname)} {...lookProps(entry.look)} borderClass="border-site-cyan" />
                  <span className="min-w-0 flex-1 truncate font-display text-[15px] font-semibold">
                    {entry.nickname}
                    {entry.me ? ` (${t('you')})` : ''}
                  </span>
                  <span className="num shrink-0 font-display text-[15px] font-bold">{format.number(entry.points ?? 0)}</span>
                </li>
              ))}
            </ol>
          )}
        </section>
      )}
    </main>
  );
}

/** Điểm hạng đổi: có dấu +/− khi khác 0 (thua ở bậc thấp nhất cũng không xuống dưới 0 điểm: hiện "0", không phải "+0"). */
function signed(delta: number, number: (value: number) => string): string {
  if (delta === 0) return '0';
  return `${delta > 0 ? '+' : '−'}${number(Math.abs(delta))}`;
}

function ResultRow({ row, total }: { row: ArenaResultRow; total: number }) {
  const t = useTranslations('student.arena');
  const format = useFormatter();
  return (
    <li className={`flex items-center gap-3 rounded-xl px-3 py-2 ${row.me ? 'bg-site-cyan-soft' : 'bg-site-paper-2'}`}>
      <span className="num w-6 shrink-0 text-center font-display text-lg font-bold">{row.placement}</span>
      <AvatarFace size={36} initial={initialOf(row.nickname)} {...lookProps(row.look)} borderClass={row.me ? 'border-site-navy' : 'border-site-orange'} />
      <span className="min-w-0 flex-1">
        <span className="block truncate font-display text-[15px] font-bold">{row.nickname}</span>
        <span className="block text-sm text-site-text-2">{t('correctOf', { correct: row.correctCount ?? 0, total })}</span>
      </span>
      <span className="num shrink-0 font-display text-xl font-bold">{format.number(row.score ?? 0)}</span>
    </li>
  );
}
