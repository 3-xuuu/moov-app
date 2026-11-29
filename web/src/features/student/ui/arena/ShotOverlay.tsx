'use client';

import { useEffect, useRef } from 'react';

/** Thời gian quả cầu bay và thời gian nổ (ms). Ngắn hơn giai đoạn xem đáp án (vài giây) để hiệu ứng xong trước câu kế tiếp. */
const FLIGHT_MS = 650;
const BURST_MS = 500;
const SPARKS = 22;

type Point = { x: number; y: number };

/**
 * Hiệu ứng "bắn pháo" của Đấu trường (Figma V2-12): em đúng và nhanh nhất câu này bắn một quả cầu từ thẻ của mình sang thẻ của các bạn rồi nổ. Chỉ là hình
 * ảnh: ai bắn do api quyết (`fired` ở bước xem đáp án), web chỉ vẽ. Vẽ bằng canvas phủ cả màn (không chặn bấm), tìm thẻ người chơi theo `data-arena-seat`.
 * Người bật "giảm chuyển động" không có canvas; thẻ bị bắn vẫn có vòng vàng tĩnh (`PlayerCard.hit`). Mỗi lần bắn là một `key` mới của component.
 */
export function ShotOverlay({ fromSeat, toSeats }: { fromSeat: number; toSeats: number[] }) {
  const ref = useRef<HTMLCanvasElement>(null);
  const targetsKey = toSeats.join(',');

  useEffect(() => {
    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    const canvas = ref.current;
    const context = canvas?.getContext('2d');
    if (!canvas || !context) return;

    const center = (seat: number): Point | null => {
      const element = document.querySelector(`[data-arena-seat="${seat}"]`);
      if (!element) return null;
      const box = element.getBoundingClientRect();
      return { x: box.left + box.width / 2, y: box.top + box.height / 2 };
    };
    const from = center(fromSeat);
    const targets = targetsKey
      .split(',')
      .filter(Boolean)
      .map((seat) => center(Number(seat)))
      .filter((point): point is Point => point !== null);
    if (!from || targets.length === 0) return;

    const ratio = Math.min(2, window.devicePixelRatio || 1);
    canvas.width = Math.round(window.innerWidth * ratio);
    canvas.height = Math.round(window.innerHeight * ratio);
    context.scale(ratio, ratio);
    const color = getComputedStyle(canvas).getPropertyValue('--site-gold').trim() || '#ffd84a';
    // Tia lửa của mỗi lần nổ: hướng và tốc độ cố định theo chỉ số (không ngẫu nhiên: cùng một câu luôn ra cùng hình).
    const sparks = Array.from({ length: SPARKS }, (_, index) => ({ angle: (index / SPARKS) * Math.PI * 2, speed: 40 + (index % 5) * 14 }));

    const position = (to: Point, progress: number): Point => {
      // Đường cong bậc hai nhô lên giữa hai thẻ.
      const control = { x: (from.x + to.x) / 2, y: Math.min(from.y, to.y) - 110 };
      const inverse = 1 - progress;
      return {
        x: inverse * inverse * from.x + 2 * inverse * progress * control.x + progress * progress * to.x,
        y: inverse * inverse * from.y + 2 * inverse * progress * control.y + progress * progress * to.y,
      };
    };

    const start = performance.now();
    let frame = 0;
    const draw = (now: number) => {
      const elapsed = now - start;
      context.clearRect(0, 0, window.innerWidth, window.innerHeight);
      context.fillStyle = color;
      for (const to of targets) {
        if (elapsed < FLIGHT_MS) {
          const progress = elapsed / FLIGHT_MS;
          for (let trail = 0; trail < 5; trail++) {
            const point = position(to, Math.max(0, progress - trail * 0.035));
            context.globalAlpha = 1 - trail * 0.2;
            context.beginPath();
            context.arc(point.x, point.y, 11 - trail * 1.6, 0, Math.PI * 2);
            context.fill();
          }
        } else if (elapsed < FLIGHT_MS + BURST_MS) {
          const burst = (elapsed - FLIGHT_MS) / BURST_MS;
          context.globalAlpha = 1 - burst;
          for (const spark of sparks) {
            context.beginPath();
            context.arc(to.x + Math.cos(spark.angle) * spark.speed * burst, to.y + Math.sin(spark.angle) * spark.speed * burst + 30 * burst * burst, 5 * (1 - burst) + 1, 0, Math.PI * 2);
            context.fill();
          }
        }
      }
      context.globalAlpha = 1;
      if (elapsed < FLIGHT_MS + BURST_MS) frame = requestAnimationFrame(draw);
    };
    frame = requestAnimationFrame(draw);
    return () => cancelAnimationFrame(frame);
  }, [fromSeat, targetsKey]);

  return <canvas ref={ref} aria-hidden="true" className="pointer-events-none fixed inset-0 z-40 size-full" />;
}
