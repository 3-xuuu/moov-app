'use client';

/* eslint-disable @next/next/no-img-element -- ảnh bìa ở bucket công khai, URL có hash nội dung, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useStudentBrand } from '../brandContext';
import { mascotArt } from '../mascot';

/**
 * Đầu trang chủ học sinh theo thương hiệu (C4): ảnh bìa của trung tâm, lời chào (chữ do trung tâm đặt, qua luật chữ tự do của api) và linh vật. Có ảnh bìa thì lời chào đặt đè lên
 * trên một lớp tối để chữ trắng luôn đọc được bất kể ảnh; không có ảnh bìa thì khối là một thẻ nền màu phụ. Chưa đặt gì (không ảnh, không lời chào, không linh vật) thì không vẽ gì.
 * Linh vật là hình trang trí (alt rỗng); ảnh bìa cũng vậy vì lời chào đã là chữ.
 */
export function BrandBanner() {
  const brand = useStudentBrand();
  const mascot = mascotArt(brand.mascot);
  if (!brand.coverUrl && !brand.greeting && !mascot) return null;
  const cover = brand.coverUrl;

  return (
    <section data-testid="brand-banner" className={`relative isolate mb-6 flex min-h-[112px] items-center gap-4 overflow-hidden rounded-[var(--radius-card)] px-5 py-4 lg:min-h-[148px] lg:px-8 ${cover ? 'text-white' : 'bg-accent-soft text-site-ink'}`}>
      {cover ? (
        <>
          <img src={cover} alt="" width={1600} height={533} className="absolute inset-0 -z-20 h-full w-full object-cover" />
          <div aria-hidden="true" className="absolute inset-0 -z-10 bg-gradient-to-r from-black/60 via-black/30 to-transparent" />
        </>
      ) : null}
      {brand.greeting ? <p className="min-w-0 flex-1 font-display text-xl leading-tight font-bold break-words lg:text-3xl">{brand.greeting}</p> : <span className="flex-1" />}
      {mascot ? <img src={mascot.src} alt="" width={mascot.width} height={mascot.height} className="h-24 w-auto shrink-0 object-contain lg:h-32" /> : null}
    </section>
  );
}
