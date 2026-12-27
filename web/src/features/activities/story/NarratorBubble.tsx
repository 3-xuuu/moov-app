'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useEffect, useMemo, useState } from 'react';
import { mascotArt } from '@/features/student/ui/mascot';
import { useStudentBrand } from '@/features/student/ui/brandContext';
import { MathText } from '../MathText';
import { canAutoplay, speak, stop } from '../readAloud/readAloud';
import { SpeakButton } from '../readAloud/SpeakButton';
import type { Mood } from '../types';
import { MOOD_ART } from './scenes';
import { useCalm } from './useCalm';

/** Lời của robot: chữ, cảm xúc và các trường đọc to của api (`speak` và `audioUrl`, audio dựng sẵn, thì có nút loa; `autoplay` tự đọc khi màn hiện). */
export type Narration = { text: string; mood: Mood; speak?: boolean; audioUrl?: string; autoplay?: boolean };

/** Kích thước thật của ba ảnh robot (để đặt width, height cho `<img>`, tránh nhảy bố cục). */
const ART: Record<'wave' | 'speak' | 'celebrate' | 'hint', { w: number; h: number }> = {
  wave: { w: 327, h: 480 },
  speak: { w: 199, h: 320 },
  celebrate: { w: 424, h: 480 },
  hint: { w: 268, h: 480 },
};

/** Cử động nhẹ theo cảm xúc (CSS, tắt khi giảm chuyển động): hào hứng thì nảy, tò mò hay nghĩ thì nghiêng đầu. */
const MOVE: Record<Mood, string> = {
  HAPPY: '',
  WAVE: '',
  EXCITED: 'story-bob',
  PROUD: 'story-bob',
  SURPRISED: 'story-bob',
  CURIOUS: 'story-nod',
  THINKING: 'story-nod',
};

/**
 * Robot linh vật của trung tâm (`mascotArt`; chưa chọn hay chọn robot thì robot Moov đổi tư thế theo cảm xúc) và bong bóng thoại. Chữ hiện dần THEO TỪ nhưng mọi từ luôn có trong DOM
 * (từ chưa tới chỉ trong suốt): bố cục không nhảy, trình đọc màn hình đọc đủ, bấm vào bong bóng để hiện hết ngay. Giảm chuyển động thì hiện đủ ngay. Chữ 22–24px, dòng 1,5, nền trắng viền
 * màu thế giới (`--map-main`), chữ navy đậm (không đặt chữ lên ảnh). Nút loa 48px dùng bộ phát chung của đọc to (`readAloud`): `autoplay` chỉ tự đọc khi em đã chạm vào trang và chưa tắt.
 */
export function NarratorBubble({ id, narration, robotClassName = '' }: { id: string; narration: Narration; /** Lớp thêm cho ảnh robot (ví dụ `lg:hidden` khi nơi dùng đã có robot lớn bên cạnh). */ robotClassName?: string }) {
  const t = useTranslations('student.story');
  const brand = useStudentBrand();
  const calm = useCalm();
  // Một công thức `$$...$$` là một từ: nó có thể chứa khoảng trắng.
  const words = useMemo(() => narration.text.split(/(\$\$[^$]+\$\$|\s+)/), [narration.text]);
  // Thứ tự của từ (không tính khoảng trắng): -1 là khoảng trắng.
  const order = useMemo(() => {
    let n = 0;
    return words.map((word) => (word.trim() === '' ? -1 : n++));
  }, [words]);
  const total = order.filter((n) => n >= 0).length;
  const [shown, setShown] = useState(0);
  const typed = calm || shown >= total;

  useEffect(() => {
    if (calm || shown >= total) return;
    const timer = window.setTimeout(() => setShown((n) => n + 1), 55);
    return () => window.clearTimeout(timer);
  }, [calm, shown, total]);

  // Tự đọc khi màn hiện (sau cử chỉ đầu: trình duyệt, nhất là iOS, chặn âm thanh trước đó). Rời màn thì dừng.
  const { audioUrl, autoplay, speak: speakable } = narration;
  useEffect(() => {
    if (!speakable || !audioUrl || !autoplay || !canAutoplay()) return;
    void speak({ id, audioUrl });
  }, [id, audioUrl, autoplay, speakable]);
  // Rời màn (đổi cảnh, "Bỏ qua", Esc, đóng truyện) thì dừng giọng đọc, kể cả khi em tự bấm loa. Mỗi cảnh dựng bubble mới (key theo cảnh), nên cleanup này chạy đúng lúc đổi cảnh.
  useEffect(() => () => stop(), []);

  const own = mascotArt(brand.mascot);
  const kind = MOOD_ART[narration.mood];
  const art = own && brand.mascot !== 'robot' ? { src: own.src, width: own.width, height: own.height } : { src: `/site/mascot-${kind}.webp`, width: ART[kind].w, height: ART[kind].h };

  return (
    <div role="group" aria-label={t(`mood.${narration.mood}`)} className="flex flex-col items-start gap-3 sm:flex-row sm:items-center sm:gap-5">
      <img src={art.src} alt="" width={art.width} height={art.height} className={`h-24 w-auto shrink-0 select-none sm:h-40 ${MOVE[narration.mood]} ${robotClassName}`} draggable={false} />
      <div
        onClick={() => setShown(total)}
        className="relative min-w-0 flex-1 rounded-3xl border-2 border-[var(--map-main,var(--site-cyan-ink))] bg-white px-5 py-4 shadow-[0_4px_0_var(--map-edge,var(--site-lift))] sm:px-6 sm:py-5"
      >
        {/* Đuôi bong bóng: hướng lên robot (điện thoại, robot ở trên) hay sang trái (robot bên trái). */}
        <span aria-hidden="true" className="absolute -top-[10px] left-10 size-4 rotate-45 border-t-2 border-l-2 border-[var(--map-main,var(--site-cyan-ink))] bg-white sm:top-1/2 sm:-left-[10px] sm:-translate-y-1/2 sm:-rotate-45" />
        <p className="font-display text-[22px] leading-[1.5] font-medium text-site-ink sm:text-2xl sm:leading-[1.5]">
          {words.map((word, i) => {
            if (order[i]! < 0) return word;
            return (
              <span key={i} className={typed || order[i]! < shown ? undefined : 'opacity-0'}>
                <MathText text={word} />
              </span>
            );
          })}
        </p>
        {speakable && audioUrl ? (
          <div className="mt-3">
            <SpeakButton large item={{ id, audioUrl }} />
          </div>
        ) : null}
      </div>
    </div>
  );
}
