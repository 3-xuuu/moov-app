'use client';

import { useEffect, useRef, useState } from 'react';

/** "m:ss" cho đồng hồ đã chờ. */
export const clock = (seconds: number) => `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;

/**
 * Số giây đã chạy của một job, tính từ MỐC THẬT (`createdAt` do api trả, nên tải lại trang hay mở ở máy khác vẫn đúng) chứ không đếm nhịp: tab nền bị
 * làm chậm cũng không lệch. Chưa có `createdAt` (đang gửi nguồn lên, job vừa tạo) hoặc mốc nằm ở TƯƠNG LAI (đồng hồ máy chậm hơn server) thì tính từ lúc màn
 * hình hiện. Đồng hồ máy NHANH hơn server thì số này lớn hơn thật; nó chỉ để người dùng hình dung, không dùng vào việc gì khác (ước tính thời gian còn lại ở
 * `useEtaSeconds` không dùng nó). Chỉ chạy khi `active`.
 */
export function useElapsed(since: string | undefined, active = true): number {
  const mounted = useRef<number | null>(null);
  const [seconds, setSeconds] = useState(0);
  useEffect(() => {
    if (!active) return;
    mounted.current ??= Date.now();
    const parsed = since ? Date.parse(since) : Number.NaN;
    const start = Number.isFinite(parsed) && parsed <= Date.now() ? parsed : mounted.current;
    const tick = () => setSeconds(Math.max(0, Math.floor((Date.now() - start) / 1000)));
    const first = window.setTimeout(tick, 0);
    const id = window.setInterval(tick, 1000);
    return () => {
      window.clearTimeout(first);
      window.clearInterval(id);
    };
  }, [since, active]);
  return seconds;
}

/**
 * Thời gian còn lại ước tính (giây), hoặc null khi chưa đủ dữ liệu. `processed` là số mục ĐÃ TỐN thời gian AI (đã soạn hay dịch, kể cả lỗi; KHÔNG tính mục
 * giữ nguyên vì api đánh dấu ngay không gọi AI), `remaining` là số mục còn phải chờ AI. Tốc độ đo từ LÚC MÀN HÌNH THẤY mục đầu tiên xong tới mục xong gần nhất
 * (cần thêm ít nhất 2 mục, một mục thì quá nhiễu), nên không dính phần dịch tên chạy trước các bài hay mục xong sẵn từ đầu, và không phụ thuộc đồng hồ server.
 * Giữa hai mục xong thì số còn lại giảm dần theo thời gian trôi, không nhảy lên. Tải lại trang thì đo lại từ đầu. Mục lỗi mà api còn giấu (job soạn bài) làm số này dư một chút.
 */
export function useEtaSeconds(processed: number, remaining: number, active = true): number | null {
  const latest = useRef({ processed, remaining });
  useEffect(() => {
    latest.current = { processed, remaining };
  });
  const [left, setLeft] = useState<number | null>(null);
  useEffect(() => {
    if (!active) return;
    let base: { t: number; p: number } | null = null;
    let last = { t: 0, p: 0 };
    const tick = () => {
      const now = Date.now();
      const { processed: p, remaining: r } = latest.current;
      if (p >= 1 && base == null) {
        base = { t: now, p };
        last = { t: now, p };
      }
      if (base == null) return;
      if (p !== last.p) last = { t: now, p };
      const finished = last.p - base.p;
      if (finished < 2 || r <= 0) {
        setLeft(null);
        return;
      }
      const perItem = (last.t - base.t) / 1000 / finished;
      setLeft(Math.max(0, Math.round(perItem * r - (now - last.t) / 1000)));
    };
    const id = window.setInterval(tick, 1000);
    return () => window.clearInterval(id);
  }, [active]);
  return left;
}

const SPINNER_SIZE = { sm: 'size-4 border-2', md: 'size-5 border-[3px]', lg: 'size-6 border-[3px]' } as const;

/** Vòng quay nhỏ, đứng yên khi người dùng chọn giảm chuyển động (vẫn có chữ kèm theo nên không mất thông tin). */
export function Spinner({ size = 'md' }: { size?: keyof typeof SPINNER_SIZE }) {
  return <span aria-hidden="true" className={`inline-block shrink-0 rounded-full border-accent/30 border-t-accent motion-safe:animate-spin ${SPINNER_SIZE[size]}`} />;
}
