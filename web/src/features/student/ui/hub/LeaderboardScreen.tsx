'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import { useState } from 'react';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { RetryNotice } from '../RetryNotice';
import { useStudentMe } from '../useStudentMe';
import { useLeaderboard, weekEnd, type LeaderboardEntry } from './gamification';
import { ClockIcon, ShieldIcon } from './icons';
import { NicknameForm } from './NicknameForm';
import { studentCourses, useStudentHome, useStudentProgress } from './queries';
import { CARD, FOCUS, H2 } from './styles';

const CENTER = 'center';

/**
 * Bảng xếp hạng tuần (V2-02): chọn khoá hoặc cả trung tâm, bục top 3, danh sách tới hạng 20, dòng của em nếu ngoài top 20.
 * Chỉ biệt danh, hạng, XP (api không trả gì khác). Khác Figma: không có tab "Lớp" (api chưa có lớp), không có mũi tên lên/xuống
 * hạng (api không giữ hạng tuần trước), không ảnh avatar hay khung (GĐ2): avatar là chữ đầu của biệt danh như `StudentAvatar`.
 */
export function LeaderboardScreen() {
  const t = useTranslations('student.leaderboard');
  const me = useStudentMe();
  const home = useStudentHome();
  const progress = useStudentProgress();
  const [picked, setPicked] = useState<string | null>(null);

  if (me.isPending) return null;
  if (!me.data) return <Card><p className="text-base text-site-text-2">{t('signedOut')}</p></Card>;

  const courses = studentCourses(home.data).map((course) => ({ id: course.courseId, title: course.title ?? '' }));
  // Mặc định là khoá đang học (như Figma mở ở tab khoá), không có khoá thì cả trung tâm. Trang chủ lỗi thì vẫn xem được bảng
  // của cả trung tâm (không cần danh sách khoá), kèm báo lỗi để tải lại các tab khoá.
  const scope = picked ?? (home.data ? (home.data.resume?.courseId ?? courses[0]?.id ?? CENTER) : home.isError ? CENTER : null);
  const scopeName = scope === CENTER ? t('wholeCenter') : (courses.find((course) => course.id === scope)?.title ?? '');
  const nickname = progress.data?.nickname ?? null;

  return (
    <div className="mx-auto flex w-full max-w-[1200px] flex-col gap-5">
      <h1 className={H2}>{t('title')}</h1>
      {progress.data?.leaderboardEnabled === false ? (
        <Card><p className="text-base text-site-text-2">{t('disabled')}</p></Card>
      ) : (
        <>
          <div role="group" aria-label={t('scope')} className="-mx-4 flex gap-2 overflow-x-auto px-4 pb-1 sm:mx-0 sm:flex-wrap sm:px-0">
            {[...courses, { id: CENTER, title: t('wholeCenter') }].map((option) => (
              <button
                key={option.id}
                type="button"
                aria-pressed={scope === option.id}
                onClick={() => setPicked(option.id)}
                className={`h-11 shrink-0 touch-manipulation rounded-xl border-2 px-4 font-display text-[15px] font-bold ${FOCUS} ${
                  scope === option.id ? 'border-site-navy bg-site-navy text-white' : 'border-site-lift bg-white text-site-text-2'
                }`}
              >
                {option.title}
              </button>
            ))}
          </div>
          {home.isError ? <RetryNotice error={home.error} onRetry={() => void home.refetch()} /> : null}
          {scope ? <Board scope={scope} scopeName={scopeName} nickname={nickname} /> : <p className="text-site-muted">…</p>}
        </>
      )}
    </div>
  );
}

function Card({ children, className = '' }: { children: React.ReactNode; className?: string }) {
  return <div className={`p-5 lg:p-6 ${CARD} ${className}`}>{children}</div>;
}

function Board({ scope, scopeName, nickname }: { scope: string; scopeName: string; nickname: string | null }) {
  const t = useTranslations('student.leaderboard');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const board = useLeaderboard(scope === CENTER ? null : scope);

  if (board.isPending) return <p className="text-site-muted">…</p>;
  if (board.isError) return <Notice tone="error">{errorText(board.error)}</Notice>;
  if (board.data.enabled === false) return <Card><p className="text-base text-site-text-2">{t('disabled')}</p></Card>;

  const entries = board.data.entries ?? [];
  const mine = board.data.me ?? null;
  const podium = entries.slice(0, 3);
  const rest = entries.slice(3);
  const end = board.data.weekStart ? weekEnd(board.data.weekStart) : null;
  // Cách vào top 10: hơn XP của hạng 10 một điểm (cùng XP thì xếp theo biệt danh, nên bằng chưa chắc vượt).
  const tenth = entries[9];
  const toTopTen = mine && (mine.rank ?? 0) > 10 && tenth ? (tenth.xp ?? 0) - (mine.xp ?? 0) + 1 : null;

  return (
    <div className="grid grid-cols-1 gap-5 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.25fr)] lg:items-start">
      <section aria-labelledby="podium-title" className="flex flex-col gap-4 rounded-[24px] lg:sticky lg:top-28 bg-site-navy px-4 pt-5 pb-4 text-white shadow-[0_5px_0_var(--site-navy-deep)] lg:px-6 lg:pt-6">
        <h2 id="podium-title" className="sr-only">{t('podium')}</h2>
        {end ? (
          <p className="flex items-center gap-2 font-display text-[15px] font-semibold text-site-sky-text">
            <ClockIcon size={18} />
            {t('weekUntil', { date: format.dateTime(end, { weekday: 'long', day: 'numeric', month: 'numeric', timeZone: 'UTC' }) })}
          </p>
        ) : null}
        {podium.length > 0 ? (
          <ol className="flex items-end justify-center gap-2 pt-12 sm:gap-3.5 lg:pt-16">
            {[podium[1], podium[0], podium[2]].map((entry) => (entry ? <Podium key={entry.rank} entry={entry} /> : null))}
          </ol>
        ) : (
          <p className="py-8 text-center text-base text-site-sky-text">{t('empty')}</p>
        )}
      </section>

      <section aria-labelledby="ranking-title" className={`p-4 lg:p-6 ${CARD}`}>
        <div className="mb-3.5 flex flex-wrap items-center justify-between gap-2">
          <h2 id="ranking-title" className="font-display text-lg font-bold text-site-ink">
            {t('top', { scope: scopeName })}
          </h2>
          <p className="flex items-center gap-1.5 text-sm text-site-muted">
            <ShieldIcon size={16} />
            {t('nicknamesOnly')}
          </p>
        </div>
        {rest.length > 0 ? (
          <ol className="flex flex-col gap-2">
            {rest.map((entry) => (
              <Row key={entry.rank} entry={entry} />
            ))}
          </ol>
        ) : (
          <p className="text-[15px] text-site-muted">{podium.length > 0 ? t('onlyPodium') : t('empty')}</p>
        )}
        {mine && (mine.rank ?? 0) > 20 ? (
          <>
            <div aria-hidden="true" className="my-3.5 border-t-2 border-dashed border-site-line-2" />
            <ol>
              <Row entry={mine} />
            </ol>
          </>
        ) : null}
        {toTopTen ? (
          <p className="mt-3.5 flex items-center gap-2 text-[15px] font-semibold text-site-orange-ink">
            <img src="/site/icon-energy.webp" alt="" width={24} height={24} className="size-6" />
            {t('toTopTen', { xp: format.number(toTopTen) })}
          </p>
        ) : null}
        {!nickname ? (
          <div className="mt-5 rounded-2xl bg-site-paper-2 p-4">
            <p className="mb-3 font-display text-base font-bold text-site-ink">{t('joinTitle')}</p>
            <p className="mb-3 text-[15px] text-site-text-2">{t('joinText')}</p>
            <NicknameForm current={null} />
          </div>
        ) : !mine ? (
          <p className="mt-3.5 text-[15px] text-site-muted">{t('noXpYet')}</p>
        ) : null}
      </section>
    </div>
  );
}

/** Bục theo hạng 1 tới 3 (vàng, bạc, đồng). Hạng ngoài khoảng đó không lên bục; nếu có thì dùng bục đồng. */
const STANDS: Record<number, string> = {
  1: 'h-[110px] bg-site-gold shadow-[0_6px_0_var(--site-gold-edge)] text-white lg:h-[150px]',
  2: 'h-[84px] bg-site-silver shadow-[0_6px_0_var(--site-silver-edge)] text-site-ink lg:h-[112px]',
  3: 'h-[64px] bg-site-bronze shadow-[0_6px_0_var(--site-bronze-edge)] text-white lg:h-[88px]',
};

function Podium({ entry }: { entry: LeaderboardEntry }) {
  const t = useTranslations('student.leaderboard');
  const format = useFormatter();
  const rank = entry.rank ?? 3;
  return (
    <li className="flex w-[30%] max-w-[170px] flex-col items-center text-center">
      <span className="sr-only">{t('rank', { rank })}</span>
      <div className="relative">
        {rank === 1 ? <img src="/site/icon-leaderboard.webp" alt="" width={56} height={58} className="absolute -top-11 left-1/2 w-12 -translate-x-1/2 lg:-top-14 lg:w-16" /> : null}
        <NickAvatar
          nickname={entry.nickname ?? ''}
          me={entry.me === true}
          className={rank === 1 ? 'size-[72px] text-3xl lg:size-[104px] lg:text-[44px]' : 'size-[60px] text-2xl lg:size-[84px] lg:text-[36px]'}
        />
      </div>
      <p className="mt-2 w-full truncate font-display text-[15px] font-bold lg:text-[17px]">
        {entry.nickname}
        {entry.me ? ` ${t('you')}` : ''}
      </p>
      <p className="num font-display text-sm font-bold text-site-reward-light">{t('xp', { xp: format.number(entry.xp ?? 0) })}</p>
      <div aria-hidden="true" className={`mt-2.5 grid w-full place-items-center rounded-t-2xl rounded-b-md font-display text-4xl font-bold lg:text-5xl ${STANDS[rank] ?? STANDS[3]}`}>
        {rank}
      </div>
    </li>
  );
}

function Row({ entry }: { entry: LeaderboardEntry }) {
  const t = useTranslations('student.leaderboard');
  const format = useFormatter();
  const me = entry.me === true;
  return (
    <li
      aria-current={me ? 'true' : undefined}
      className={`flex min-h-[58px] items-center gap-3 rounded-2xl border-2 px-3 font-display text-base font-semibold text-site-ink lg:gap-3.5 lg:px-4 ${
        me ? 'border-site-orange bg-site-orange-soft shadow-[0_4px_0_var(--site-orange-edge)]' : 'border-site-lift bg-site-paper-2'
      }`}
    >
      <span className="num w-8 text-center text-lg font-bold text-site-muted">
        <span className="sr-only">{t('rank', { rank: entry.rank ?? 0 })}</span>
        <span aria-hidden="true">{entry.rank}</span>
      </span>
      <NickAvatar nickname={entry.nickname ?? ''} me={me} className="size-10 text-[17px]" />
      <span className="min-w-0 flex-1 truncate">
        {entry.nickname}
        {me ? ` ${t('you')}` : ''}
      </span>
      <span className="num flex items-center gap-1.5 font-bold text-site-orange-ink">
        <img src="/site/icon-star.webp" alt="" width={24} height={24} className="size-6" />
        {t('xp', { xp: format.number(entry.xp ?? 0) })}
      </span>
    </li>
  );
}

/** Chữ đầu của biệt danh trong vòng tròn (không có ảnh avatar ở GĐ1). Dòng của em viền cam. */
function NickAvatar({ nickname, me, className }: { nickname: string; me: boolean; className: string }) {
  const initial = Array.from(nickname.trim())[0]?.toLocaleUpperCase() ?? '?';
  return (
    <span
      aria-hidden="true"
      className={`grid shrink-0 place-items-center rounded-full border-[3px] bg-site-navy font-display font-bold text-white ${me ? 'border-site-orange' : 'border-site-cyan'} ${className}`}
    >
      {initial}
    </span>
  );
}
