/**
 * Service worker của app học sinh (AGENTS.md, mục PWA "Service worker và mạng"; plan mục 4.10). Chỉ cache file tĩnh của bản
 * build (`/_next/static/*`, có hash trong tên nên không bao giờ cũ) và ảnh, font, icon trong `public` (`/site/*`, `/icon-*`).
 * KHÔNG cache `/api/*` và KHÔNG cache trang (HTML): máy dùng chung trong nhà sẽ lộ dữ liệu của em khác, và trang render theo
 * request (nonce CSP). Mất mạng thì trang báo bằng banner, câu trả lời giữ trong bộ nhớ và gửi lại cùng `clientAttemptId`.
 *
 * Tên cache gắn với phiên bản: mỗi lần deploy server khởi động lại nên `VERSION` đổi, service worker mới cài song song và chờ;
 * trang hiện "Có bản mới, tải lại" (`PwaRuntime`), bấm thì gửi `SKIP_WAITING` rồi tải lại, không để em kẹt ở JS cũ gọi API mới.
 * Đường dẫn có dấu chấm nên `proxy.ts` không viết lại: mọi host (trang Moov, trung tâm) dùng chung file này, scope theo origin.
 */
// Dựng tĩnh lúc build: `VERSION` là giờ build (hoặc mã commit nếu có), nên mỗi bản build một tên cache, cùng bản thì ổn định.
export const dynamic = 'force-static';
const VERSION = process.env.VERCEL_GIT_COMMIT_SHA ?? process.env.BUILD_ID ?? String(Date.now());

const SCRIPT = `
const CACHE = 'moov-static-${VERSION}';
self.addEventListener('install', () => {});
self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    for (const key of await caches.keys()) if (key !== CACHE) await caches.delete(key);
    await self.clients.claim();
  })());
});
self.addEventListener('message', (event) => {
  if (event.data === 'SKIP_WAITING') self.skipWaiting();
});
const cacheable = (url) =>
  url.origin === self.location.origin &&
  (url.pathname.startsWith('/_next/static/') || url.pathname.startsWith('/site/') || /^\\/(icon-|apple-touch-icon|favicon)/.test(url.pathname));
self.addEventListener('fetch', (event) => {
  const request = event.request;
  if (request.method !== 'GET') return;
  const url = new URL(request.url);
  if (!cacheable(url)) return;
  event.respondWith((async () => {
    const cache = await caches.open(CACHE);
    const hit = await cache.match(request);
    if (hit) return hit;
    const response = await fetch(request);
    if (response.ok && response.type === 'basic') event.waitUntil(cache.put(request, response.clone()).catch(() => {}));
    return response;
  })());
});
`;

export function GET() {
  return new Response(SCRIPT, {
    headers: {
      'Content-Type': 'text/javascript; charset=utf-8',
      // Trình duyệt luôn hỏi lại file này, để thấy bản mới ngay sau deploy.
      'Cache-Control': 'no-cache, no-store, must-revalidate',
    },
  });
}
