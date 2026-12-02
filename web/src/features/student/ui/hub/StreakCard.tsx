'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { CheckIcon, FlameIcon } from './icons';
import { useNow } from '@/shared/useNow';
import { useStudentProgress } from './queries';
import { CARD } from './styles';

type DayState = 'learned' | 'today' | 'idle' | 'future';

/**
 * Bảy ô thứ Hai tới Chủ nhật của tuần này. Api chỉ trả độ dài chuỗi (`streak`) và hôm nay đã học chưa (`activeToday`),
 * nên chỉ đánh dấu được các ngày NẰM TRONG chuỗi hiện tại: chuỗi kết thúc hôm nay nếu đã học, không thì hôm qua. Ngày ngoài
 * chuỗi để trống (có thể em đã học rồi nghỉ, api không nói), không tô như "bỏ lỡ". Ngày tính theo giờ của máy; api tính
 * streak theo múi giờ trung tâm, ở Việt Nam hai cái trùng nhau.
 */
function weekDays(now: number, streak: number, activeToday: boolean): DayState[] {
  const today = new Date(now);
  today.setHours(0, 0, 0, 0);
  const todayIndex = (today.getDay() + 6) % 7; // thứ Hai = 0
  const chainEnd = activeToday ? 0 : 1; // số ngày lùi từ hôm nay tới ngày cuối của chuỗi
  return Array.from({ length: 7 }, (_, index) => {
    const back = todayIndex - index; // số ngày lùi từ hôm nay tới ô này
    if (back < 0) return 'future';
    if (streak > 0 && back >= chainEnd && back < chainEnd + streak) return 'learned';
    return back === 0 ? 'today' : 'idle';
  });
}

/** Chuỗi ngày học (V1-01 cột phải, V3-07 dải dưới): số ngày liên tiếp, kỷ lục, các ngày trong tuần. */
export function StreakCard() {
  const t = useTranslations('student.hub');
  const progress = useStudentProgress();
  const now = useNow();
  if (!progress.data || now === null) return null;
  const streak = progress.data.streak ?? 0;
  const best = progress.data.streakBest ?? 0;
  const days = weekDays(now, streak, progress.data.activeToday ?? false);
  const names = t('weekdays').split(',');
  const todayIndex = (new Date(now).getDay() + 6) % 7;

  const cell = (state: DayState, index: number, small: boolean) => {
    const base = small ? 'h-6 w-3.5 rounded-[calc(5px*var(--tenant-radius-scale,1))]' : 'flex h-12 flex-1 flex-col items-center justify-center gap-0.5 rounded-xl font-display text-[13px] font-bold';
    const tone =
      state === 'learned'
        ? 'bg-site-cyan-soft text-site-cyan-ink'
        : state === 'today'
          ? 'border-2 border-site-orange bg-white text-site-orange-edge'
          : 'bg-site-paper-2 text-site-muted';
    return (
      <li key={index} className={`${base} ${tone} ${small && state === 'learned' ? 'bg-site-cyan' : ''}`}>
        {small ? null : state === 'learned' ? <CheckIcon size={14} /> : state === 'today' ? <FlameIcon size={14} /> : null}
        {small ? null : <span>{names[index]}</span>}
        <span className="sr-only">
          {names[index]}: {t(`day.${index === todayIndex && state !== 'learned' ? 'today' : state}`)}
        </span>
      </li>
    );
  };

  // Một thẻ cho cả hai cỡ: điện thoại là dải gọn (V3-07, ô ngày nhỏ cạnh chữ), máy tính là thẻ lớn (V1-01, ô ngày có tên).
  return (
    <section aria-labelledby="streak-title" className={`px-4 py-3.5 lg:px-6 lg:py-5 ${CARD}`}>
      <div className="flex items-center gap-3 lg:gap-4">
        <img src="/site/badge-streak.webp" alt="" width={60} height={60} className="size-12 shrink-0 lg:size-[60px]" />
        <div className="min-w-0 flex-1">
          <h2 id="streak-title" className="font-display text-base leading-tight font-bold text-site-ink lg:text-[30px]">
            {t('streakDays', { count: streak })}
          </h2>
          <p className="text-[13px] leading-snug text-site-muted lg:hidden">{progress.data.activeToday ? t('streakKept') : t('streakKeep')}</p>
          <p className="hidden text-[15px] text-site-muted lg:block">{t('streakBest', { count: best })}</p>
        </div>
        <ul className="flex shrink-0 gap-[3px] lg:hidden">{days.map((state, index) => cell(state, index, true))}</ul>
      </div>
      <ul className="mt-4 hidden gap-2 lg:flex">{days.map((state, index) => cell(state, index, false))}</ul>
    </section>
  );
}
