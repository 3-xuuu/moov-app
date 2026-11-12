'use client';

import { useEffect } from 'react';

/**
 * Cuộn tới phần tử của hash trên URL sau khi trang hiện. Trang công khai render theo request và stream (có loading.tsx),
 * nên lúc trình duyệt xử lý hash phần tử đích có thể chưa có trong DOM và trang đứng ở đầu.
 */
export function HashScroll() {
  useEffect(() => {
    const id = window.location.hash.slice(1);
    if (id) document.getElementById(id)?.scrollIntoView();
  }, []);
  return null;
}
