'use client';

import { useEffect, useRef, useState } from 'react';

/** Bề ngang khả dụng của phần tử (ResizeObserver) chia cho bề ngang thiết kế, tối đa `max`: phòng thiết kế ở 360px co theo màn hình. Lượt render đầu (server, chưa đo) là 1. */
export function useFitScale<T extends HTMLElement>(designWidth: number, max = 1.25): [React.RefObject<T | null>, number, boolean] {
  const ref = useRef<T>(null);
  const [scale, setScale] = useState(1);
  // Đã đo xong bề ngang lần đầu chưa: trước đó mọi chiều cao còn theo tỉ lệ 1, cuộn tới một phòng lúc này sẽ lệch khi các phòng co giãn.
  const [measured, setMeasured] = useState(false);
  useEffect(() => {
    const element = ref.current;
    if (!element) return;
    const measure = () => {
      setScale(Math.min(max, Math.max(0.5, element.clientWidth / designWidth)));
      setMeasured(true);
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, [designWidth, max]);
  return [ref, scale, measured];
}

/** Phần tử đã (hoặc sắp) vào màn hình chưa: `rootMargin` cho phép tải trước. Một khi đã gần thì giữ true (không dỡ ảnh khi cuộn ra xa). */
export function useNearViewport<T extends HTMLElement>(rootMargin = '700px'): [React.RefObject<T | null>, boolean] {
  const ref = useRef<T>(null);
  // Không có IntersectionObserver (môi trường cũ) thì coi như gần: tải luôn, không chờ.
  const [near, setNear] = useState(() => typeof IntersectionObserver === 'undefined');
  useEffect(() => {
    const element = ref.current;
    if (!element || near || typeof IntersectionObserver === 'undefined') return;
    const observer = new IntersectionObserver((entries) => {
      if (entries.some((entry) => entry.isIntersecting)) {
        setNear(true);
        observer.disconnect();
      }
    }, { rootMargin });
    observer.observe(element);
    return () => observer.disconnect();
  }, [near, rootMargin]);
  return [ref, near];
}
