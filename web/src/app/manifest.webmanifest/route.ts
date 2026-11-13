import { headers } from 'next/headers';
import { getPublicCenter } from '@/shared/api/server';
import { SLUG } from '@/shared/slug';

const APP_DOMAIN = process.env.APP_DOMAIN ?? 'app.moovpark.com';

/**
 * Manifest PWA của app học sinh, mỗi trung tâm một bản (AGENTS.md, mục PWA; plan mục 4.10). Đường dẫn có dấu chấm nên
 * `proxy.ts` không viết lại sang `/t/<slug>`: route này tự đọc host. Host không phải trung tâm (trang Moov) thì 404: trang
 * Moov không cài thành app. Icon cắt sẵn từ logo trung tâm (`IconUrls`); trung tâm chưa có logo thì dùng icon Moov.
 */
export async function GET() {
  const host = ((await headers()).get('host') ?? '').split(':')[0].toLowerCase();
  const suffix = `.${APP_DOMAIN}`;
  const slug = host.endsWith(suffix) ? host.slice(0, -suffix.length) : '';
  if (!SLUG.test(slug)) return new Response('Not found', { status: 404 });

  const center = await getPublicCenter(slug);
  if (!center) return new Response('Not found', { status: 404 });

  const name = center.appName ?? center.name ?? slug;
  const icons = center.icons?.icon192
    ? [
        { src: center.icons.icon192, sizes: '192x192', type: 'image/png' },
        { src: center.icons.icon512, sizes: '512x512', type: 'image/png' },
        { src: center.icons.maskable512, sizes: '512x512', type: 'image/png', purpose: 'maskable' },
      ].filter((icon) => icon.src)
    : [
        // Chrome trên Android chỉ cho cài app khi manifest có icon 512px. icon-512.png là dấu Moov cỡ gốc trên nền trắng,
        // nằm trong vùng an toàn nên dùng được cả làm icon maskable.
        { src: '/icon-192.png', sizes: '192x192', type: 'image/png' },
        { src: '/icon-512.png', sizes: '512x512', type: 'image/png' },
        { src: '/icon-512.png', sizes: '512x512', type: 'image/png', purpose: 'maskable' },
      ];

  const manifest = {
    name,
    // Màn hình chính chỉ hiện khoảng 12 ký tự dưới icon.
    short_name: Array.from(name).slice(0, 12).join('').trim(),
    start_url: '/',
    scope: '/',
    display: 'standalone',
    background_color: '#f2f6fb',
    theme_color: '#f2f6fb',
    lang: center.locale ?? 'vi',
    icons,
  };
  return new Response(JSON.stringify(manifest), {
    headers: { 'Content-Type': 'application/manifest+json; charset=utf-8', 'Cache-Control': 'no-cache' },
  });
}
