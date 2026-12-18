/* eslint-disable @next/next/no-img-element -- ảnh của trung tâm trong bucket công khai và hình tĩnh trong public/site, không qua image optimizer (AGENTS.md) */

/**
 * Ô ảnh của trang giới thiệu khoá. Có `src` (ảnh trung tâm đã tải lên ở Studio) thì hiện ảnh; chưa có thì hiện hình minh hoạ của Moov (không để ô trống,
 * không ghi chữ nhắc trên trang công khai: nhắc "còn thiếu gì" là việc của Studio).
 */
export function Photo({ src, alt, planet, className = '' }: { src?: string; alt?: string; planet: string; className?: string }) {
  if (src) {
    return <img src={src} alt={alt ?? ''} loading="lazy" className={`size-full rounded-2xl object-cover ${className}`} />;
  }
  return (
    <div aria-hidden="true" className={`flex size-full items-center justify-center rounded-2xl bg-site-lift p-4 ${className}`}>
      <img src={`/site/${planet}.webp`} alt="" width={96} height={96} className="size-20 object-contain sm:size-28" />
    </div>
  );
}
