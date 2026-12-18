'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { AvatarFace } from '../hub/AvatarFace';
import { lookProps } from '../hub/avatars';
import { useTierName } from './ArenaShell';
import type { ArenaPlayer } from './arena';
import { useRemainingMs } from './useArenaMatch';

/** Chữ đầu của biệt danh cho avatar (học sinh không có ảnh trong hệ thống: dữ liệu trẻ em). */
export function initialOf(nickname: string | undefined): string | undefined {
  return nickname ? Array.from(nickname.trim())[0]?.toLocaleUpperCase() : undefined;
}

/**
 * Em đứng đầu danh sách, rồi các bạn theo thứ tự của api. Chỗ ngồi (`seat`) là vị trí trong danh sách này: hiệu ứng bắn tìm thẻ người chơi theo `data-arena-seat`.
 * Ảnh chụp của api không có id học sinh, nên nhận ra người chơi chỉ bằng biệt danh (duy nhất trong trung tâm).
 */
export function orderPlayers(players: ArenaPlayer[]): ArenaPlayer[] {
  return [...players.filter((player) => player.me), ...players.filter((player) => !player.me)];
}

/**
 * Thẻ người chơi (Figma `pcard`): avatar, biệt danh, cấp và bậc, điểm và thanh so với người dẫn đầu. Em là thẻ navy, bạn là thẻ cam (chữ navy đậm trên cam,
 * như nút cam: chữ trắng trên cam không đủ tương phản). `hit` là vòng vàng quanh thẻ bị bắn trúng (có cả khi tắt hiệu ứng chuyển động).
 */
export function PlayerCard({ player, seat, maxScore, answeredHint, hit }: { player: ArenaPlayer; seat: number; maxScore: number; answeredHint: boolean; hit: boolean }) {
  const t = useTranslations('student.arena');
  const format = useFormatter();
  const tierName = useTierName();
  const me = player.me === true;
  const share = maxScore > 0 ? Math.round(((player.score ?? 0) / maxScore) * 100) : 0;
  return (
    <div
      data-arena-seat={seat}
      className={`flex min-w-0 items-center gap-3 rounded-[calc(20px*var(--tenant-radius-scale,1))] p-3 transition-shadow duration-200 sm:p-4 ${
        me ? 'bg-site-navy text-white' : 'bg-site-orange text-site-night'
      } ${hit ? 'ring-4 ring-site-gold' : ''}`}
    >
      <AvatarFace size={52} initial={initialOf(player.nickname)} {...lookProps(player.look)} borderClass={me ? 'border-white' : 'border-site-night'} />
      <div className="min-w-0 flex-1">
        <p className="truncate font-display text-base font-bold sm:text-lg">
          {player.nickname}
          {me ? <span className="font-semibold"> · {t('you')}</span> : null}
        </p>
        <p className={`truncate text-sm font-semibold ${me ? 'text-white/85' : 'text-site-night/80'}`}>
          {t('levelShort', { level: player.level ?? 1 })} · {tierName(player.tier)}
        </p>
        <div className={`mt-1.5 h-2.5 overflow-hidden rounded-full ${me ? 'bg-white/25' : 'bg-site-night/20'}`}>
          <div className={`h-full rounded-full transition-[width] duration-300 motion-reduce:transition-none ${me ? 'bg-site-gold' : 'bg-site-night'}`} style={{ width: `${share}%` }} />
        </div>
      </div>
      <div className="shrink-0 text-right">
        <p className="num font-display text-2xl font-bold sm:text-3xl">{format.number(player.score ?? 0)}</p>
        {answeredHint && player.answered ? <p className="text-xs font-bold">{me ? t('youAnswered') : t('answered')}</p> : null}
      </div>
    </div>
  );
}

/** Vòng đồng hồ của câu hỏi (Figma `timer`): vòng cạn dần theo thời gian còn lại, số giây ở giữa. Đỏ khi còn dưới 4 giây. */
export function TimerRing({ phaseEndsInMs, receivedAt, totalMs, size = 88, running }: { phaseEndsInMs: number; receivedAt: number; totalMs: number; size?: number; running: boolean }) {
  const t = useTranslations('student.arena');
  const remaining = useRemainingMs(phaseEndsInMs, receivedAt);
  const radius = 44;
  const circumference = 2 * Math.PI * radius;
  const fraction = running && totalMs > 0 ? Math.min(1, remaining / totalMs) : 0;
  const seconds = Math.ceil(remaining / 1000);
  const urgent = running && remaining < 4000;
  return (
    <div role="timer" aria-label={t('timer')} className="relative grid shrink-0 place-items-center" style={{ width: size, height: size }}>
      <svg viewBox="0 0 100 100" className="absolute inset-0 -rotate-90" aria-hidden="true">
        <circle cx="50" cy="50" r={radius} strokeWidth="9" className="fill-white stroke-site-lift" />
        <circle
          cx="50"
          cy="50"
          r={radius}
          fill="none"
          strokeWidth="9"
          strokeLinecap="round"
          className={urgent ? 'stroke-site-red-ink' : 'stroke-site-cyan'}
          strokeDasharray={circumference}
          strokeDashoffset={circumference * (1 - fraction)}
        />
      </svg>
      <span className={`num relative font-display text-2xl font-bold sm:text-3xl ${urgent ? 'text-site-red-ink' : 'text-site-ink'}`}>{running ? seconds : '·'}</span>
    </div>
  );
}
