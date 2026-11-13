'use client';

import { useEffect, useState, type ReactNode } from 'react';

/**
 * Khung của thanh trên. Luôn dính ở đầu màn hình khi cuộn. Trang có `overlay` (trang chủ) thì lúc ở đầu trang thanh trên
 * trong suốt và đè lên ảnh hero; cuộn xuống thì có nền trắng và bóng nhẹ. Con của khung đổi màu chữ theo
 * `data-top="true"` bằng biến thể `group-data-[top=true]/header:`. Trang không có `overlay` luôn nền trắng.
 */
export function HeaderFrame({ overlay = false, children }: { overlay?: boolean; children: ReactNode }) {
  const [scrolled, setScrolled] = useState(false);

  useEffect(() => {
    const update = () => setScrolled(window.scrollY > 24);
    update();
    window.addEventListener('scroll', update, { passive: true });
    return () => window.removeEventListener('scroll', update);
  }, []);

  const transparent = overlay && !scrolled;

  return (
    <header
      data-top={transparent}
      className={`group/header z-40 pt-[env(safe-area-inset-top)] transition-[background-color,box-shadow,border-color] duration-200 ${overlay ? 'fixed inset-x-0 top-0' : 'sticky top-0'} border-b ${
        transparent ? 'border-transparent bg-transparent' : 'border-site-line bg-white/95 shadow-[0_8px_24px_rgba(11,31,68,0.06)] backdrop-blur'
      }`}
    >
      {children}
    </header>
  );
}
