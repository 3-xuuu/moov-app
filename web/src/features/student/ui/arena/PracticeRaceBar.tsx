'use client';

import Link from 'next/link';
import { useEffect, useState } from 'react';
import { useTranslations } from 'next-intl';
import { usePracticeDuel } from './practice';

/**
 * Thanh đua của đấu thực hành, hiện NGAY trong trình soạn thật (Scratch, ScratchJr, App Inventor) khi em đang trong một trận đang chạy của CHÍNH bài này: đồng hồ còn lại và phần trăm
 * tiêu chí đạt của hai bạn, cùng lối về màn trận. Dùng chung bộ hỏi mỗi giây của màn trận (`usePracticeDuel`, react-query gộp request), nên không thêm gánh cho api. Không có trận, trận
 * của bài khác hay đã kết thúc thì không hiện gì.
 */
export function PracticeRaceBar({ activityId }: { activityId: string }) {
  const t = useTranslations('student.arena.practice');
  const query = usePracticeDuel();
  const duel = query.data?.duel;
  const running = !!duel && duel.status === 'RUNNING' && duel.task.activityId === activityId;
  // Đồng hồ chạy ở máy từ mốc lần hỏi gần nhất (`remainingSeconds` của api tại `dataUpdatedAt`, không so giờ máy với giờ server): mất mạng giữa chừng thì số vẫn giảm đúng, không đứng yên.
  const [tick, setTick] = useState<number | null>(null);
  useEffect(() => {
    if (!running) return;
    const timer = setInterval(() => setTick(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [running]);
  if (!duel || !running) return null;
  // Lần hỏi còn mới (dưới 2,5 giây) thì tin số của api; chỉ khi các lần hỏi hỏng liên tiếp mới tự đếm lùi ở máy, nên số không giật khi hai nhịp (hỏi và đồng hồ) lệch pha.
  const sinceUpdate = tick === null ? 0 : tick - query.dataUpdatedAt;
  const elapsed = sinceUpdate > 2500 ? Math.floor(sinceUpdate / 1000) : 0;
  const left = Math.max(0, duel.remainingSeconds - elapsed);
  const minutes = Math.floor(left / 60);
  const seconds = String(left % 60).padStart(2, '0');
  const low = left <= 60;
  return (
    <div className="mb-2 flex flex-wrap items-center gap-x-4 gap-y-2 rounded-2xl bg-site-night px-4 py-2 text-white">
      <p role="timer" aria-label={t('timeLeft')} className={`num rounded-xl px-3 py-1 font-display text-xl font-bold ${low ? 'bg-site-orange text-white' : 'bg-white text-site-ink'}`}>
        {minutes}:{seconds}
      </p>
      <p className="num font-display text-sm font-semibold">
        {t('you')} {duel.me.percent}%
      </p>
      {duel.other ? (
        <p className="num font-display text-sm font-semibold">
          {duel.other.nickname ?? ''} {duel.other.percent}%
        </p>
      ) : null}
      <Link href="/arena/practice" className="ml-auto font-display text-sm font-semibold underline underline-offset-2">
        {t('backToRace')}
      </Link>
    </div>
  );
}
