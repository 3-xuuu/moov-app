'use client';

import { useTranslations } from 'next-intl';
import { AvatarFace } from './AvatarFace';
import { frameOverhang } from './frameGeometry';
import { useStudentProgress } from './queries';

/**
 * Avatar của chính học sinh đang đăng nhập: Moov AI mặc trang phục và khung đã mua ở Cửa hàng (`progress.outfit`,
 * `progress.frame`), chưa mua gì thì chữ đầu của biệt danh trên nền navy, chưa đặt biệt danh thì hình người. Xem `AvatarFace`.
 */
export function StudentAvatar({ size, showLevel = false, hangFrame = false }: { size: number; showLevel?: boolean; hangFrame?: boolean }) {
  const t = useTranslations('student.hub');
  const progress = useStudentProgress();
  const initial = progress.data?.nickname ? Array.from(progress.data.nickname.trim())[0]?.toLocaleUpperCase() : undefined;
  const face = <AvatarFace size={size} hangFrame={hangFrame} initial={initial} outfit={progress.data?.outfit} frame={progress.data?.frame} avatar={progress.data?.avatar} />;
  if (!showLevel || !progress.data) return face;
  // Thanh trên: khung rủ xuống đè lên nội dung, thay cho vòng tiến độ (hai vòng đồng tâm chồng nhau); chỉ giữ nhãn cấp. Avatar dời xuống đủ để phần khung nhô lên
  // (đầu rồng) không vượt khỏi mép trên màn hình.
  const overhang = hangFrame ? frameOverhang(progress.data.frame, size) : null;
  if (overhang) {
    return (
      <span className="relative inline-grid shrink-0 place-items-center" style={{ width: size, height: size, transform: `translateY(${Math.max(0, overhang.top - 8)}px)` }} title={t('levelTitle', { xp: progress.data.xp ?? 0 })}>
        {face}
        <span className="num absolute -bottom-1 left-1/2 -translate-x-1/2 rounded-full bg-site-navy px-1.5 font-display text-[10px] leading-4 font-bold whitespace-nowrap text-white">
          {t('level', { level: progress.data.level ?? 1 })}
          <span className="sr-only"> {t('levelLabel', { xp: progress.data.xp ?? 0 })}</span>
        </span>
      </span>
    );
  }
  // Vòng tiến độ tới cấp kế (`levelXp` trên `nextLevelXp`, hai số của /progress) quanh avatar và nhãn "Lv N" ở đáy (Figma V1-01, V2-01).
  const span = progress.data.nextLevelXp ?? 0;
  const fraction = span > 0 ? Math.min(1, Math.max(0, (progress.data.levelXp ?? 0) / span)) : 0;
  const ring = size + 10;
  const radius = (ring - 4) / 2;
  const circumference = 2 * Math.PI * radius;
  return (
    <span className="relative inline-grid shrink-0 place-items-center" style={{ width: ring, height: ring }} title={t('levelTitle', { xp: progress.data.xp ?? 0 })}>
      <svg aria-hidden="true" width={ring} height={ring} viewBox={`0 0 ${ring} ${ring}`} className="absolute inset-0 -rotate-90">
        <circle cx={ring / 2} cy={ring / 2} r={radius} fill="none" stroke="rgba(11,31,68,0.15)" strokeWidth="4" />
        <circle cx={ring / 2} cy={ring / 2} r={radius} fill="none" stroke="var(--site-orange)" strokeWidth="4" strokeLinecap="round" strokeDasharray={circumference} strokeDashoffset={circumference * (1 - fraction)} />
      </svg>
      {face}
      <span className="num absolute -bottom-1 left-1/2 -translate-x-1/2 rounded-full bg-site-navy px-1.5 font-display text-[10px] leading-4 font-bold whitespace-nowrap text-white">
        {t('level', { level: progress.data.level ?? 1 })}
        <span className="sr-only"> {t('levelLabel', { xp: progress.data.xp ?? 0 })}</span>
      </span>
    </span>
  );
}
