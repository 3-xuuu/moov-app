'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useEffect, useRef } from 'react';
import { sfx } from '../fx/sfx';
import { AvatarFace } from '../hub/AvatarFace';
import { lookProps } from '../hub/avatars';
import { useTierName } from './ArenaShell';
import type { ArenaPlayer, ArenaSnapshot } from './arena';
import { initialOf, orderPlayers } from './MatchParts';
import { useRemainingMs } from './useArenaMatch';

/**
 * Ghép được trận, đếm ngược trước câu đầu (Figma V2-11): hai bên đối đầu, chữ VS và số đếm ngược. Trận nhóm xếp các người chơi thành lưới. Tên đối thủ
 * chỉ là biệt danh, cấp và bậc (api không gửi gì khác về một bạn chơi).
 */
export function VersusStage({ snapshot, receivedAt }: { snapshot: ArenaSnapshot; receivedAt: number }) {
  const t = useTranslations('student.arena');
  const remaining = useRemainingMs(snapshot.phaseEndsInMs ?? 0, receivedAt);
  const players = orderPlayers(snapshot.players ?? []);
  const duel = snapshot.mode !== 'GROUP' && players.length === 2;
  const seconds = Math.max(1, Math.ceil(remaining / 1000));

  // Âm thanh: "ting" một lần khi ghép được trận, rồi mỗi giây đếm ngược một nhịp; nhịp cuối (số 1, ngay trước câu đầu) cao hơn. Ref chặn lần chạy đôi
  // của effect ở StrictMode (dev) và nhịp lặp khi màn vẽ lại mà số giây không đổi.
  const matched = useRef(false);
  const lastSecond = useRef(seconds);
  useEffect(() => {
    if (matched.current) return;
    matched.current = true;
    sfx.match();
  }, []);
  useEffect(() => {
    if (lastSecond.current === seconds) return;
    lastSecond.current = seconds;
    if (seconds <= 1) sfx.go();
    else sfx.tick();
  }, [seconds]);

  return (
    <main className="mx-auto flex w-full max-w-[1100px] flex-1 flex-col items-center justify-center gap-6 px-4 py-8 sm:px-7">
      <h1 className="rounded-full bg-site-navy px-6 py-2.5 font-display text-lg font-bold text-white sm:text-xl">
        {t(`mode.${snapshot.mode === 'GROUP' ? 'GROUP' : 'DUEL'}.name`)} · {t('questionsCount', { count: snapshot.totalQuestions ?? 0 })}
      </h1>
      {duel ? (
        <div className="grid w-full grid-cols-[1fr_auto_1fr] items-center gap-3 sm:gap-8">
          <Fighter player={players[0]} tone="me" />
          <p aria-hidden="true" className="font-display text-5xl font-bold text-site-gold sm:text-7xl">
            {t('vs')}
          </p>
          <Fighter player={players[1]} tone="opponent" />
        </div>
      ) : (
        <ul className="grid w-full grid-cols-2 gap-4 sm:grid-cols-4">
          {players.map((player, index) => (
            <li key={player.nickname ?? index}>
              <Fighter player={player} tone={player.me ? 'me' : 'opponent'} />
            </li>
          ))}
        </ul>
      )}
      <div className="grid size-28 place-items-center rounded-full bg-white sm:size-36" role="timer" aria-label={t('startsIn')}>
        <span className="num font-display text-6xl font-bold text-site-orange sm:text-8xl">{seconds}</span>
      </div>
      <p className="flex max-w-xl items-center gap-2 rounded-2xl bg-site-night/80 px-4 py-3 text-center text-[15px] font-semibold text-white">
        <img src="/site/badge-energy.webp" alt="" width={30} height={30} className="size-7 shrink-0" />
        {t('tip')}
      </p>
    </main>
  );
}

function Fighter({ player, tone }: { player: ArenaPlayer | undefined; tone: 'me' | 'opponent' }) {
  const t = useTranslations('student.arena');
  const tierName = useTierName();
  if (!player) return null;
  return (
    <div className="flex min-w-0 flex-col items-center gap-2 text-center">
      <AvatarFace size={96} initial={initialOf(player.nickname)} {...lookProps(player.look)} borderClass={tone === 'me' ? 'border-site-cyan' : 'border-site-orange'} />
      <p className="max-w-full truncate font-display text-xl font-bold text-white sm:text-3xl">
        {player.nickname}
        {player.me ? <span className="sr-only"> ({t('you')})</span> : null}
      </p>
      <p className="flex flex-wrap items-center justify-center gap-2 font-display text-sm font-bold">
        <span className={`rounded-full px-3 py-1 ${tone === 'me' ? 'bg-site-navy text-white' : 'bg-site-orange text-site-night'}`}>{t('levelShort', { level: player.level ?? 1 })}</span>
        <span className="rounded-full bg-white px-3 py-1 text-site-ink">{tierName(player.tier)}</span>
      </p>
    </div>
  );
}
