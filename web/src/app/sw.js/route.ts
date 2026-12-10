/**
 * Service worker của app học sinh (AGENTS.md, mục PWA "Service worker và mạng"; plan mục 4.10). Chỉ cache file tĩnh của bản
 * build (`/_next/static/*`, có hash trong tên nên không bao giờ cũ) và ảnh, font, icon trong `public` (`/site/*`, `/icon-*`), cộng `/runner/*`, `/stage/*` và `/jr/*`
 * (đường dẫn `/stage/<phiên bản>/` và `/jr/<phiên bản>/` bất biến; chỉ trang khung `moov.html`, `editor.html` đi qua đây, xem ghi chú ở `cacheable`; phải giữ mọi file dưới hai thư mục này bất biến theo phiên bản).
 * KHÔNG cache `/api/*` (MỘT ngoại lệ: `/api/public/read-aloud/<id>`, audio đọc to của khoá Scratch Jr, K8; xem `AUDIO_CACHE` ở dưới) và KHÔNG cache trang (HTML) của app (ngoại lệ duy nhất là hai khung `/stage/<phiên bản>/moov.html`, `/jr/<phiên bản>/editor.html` nói trên): máy dùng chung trong nhà sẽ lộ dữ liệu của em khác, và trang render theo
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
// Audio đọc to (K8) giữ trong cache RIÊNG, không theo phiên bản build: file nặng hơn file tĩnh và đổi nội dung theo id (đổi giọng là id mới), nên deploy mới không được xoá nó
// (em đang học offline sẽ mất giọng đọc). Đường /api/public/read-aloud/<id> không cookie, không có dữ liệu của em hay của trung tâm: chỉ giọng đọc đề bài. KHÔNG BAO GIỜ giữ /api/student.
const AUDIO_CACHE = 'moov-read-aloud-v1';
const AUDIO_PATH = '/api/public/read-aloud/';
const AUDIO_MAX_ENTRIES = 400;
// Trần TỔNG dung lượng (byte): mỗi file tới 5 MiB nên chỉ đếm số file không đủ để giữ bộ nhớ của máy. Quá thì bỏ file giữ lâu nhất trước.
const AUDIO_MAX_BYTES = 40 * 1024 * 1024;
self.addEventListener('install', () => {});
self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    for (const key of await caches.keys()) if (key !== CACHE && key !== AUDIO_CACHE) await caches.delete(key);
    await self.clients.claim();
  })());
});
self.addEventListener('message', (event) => {
  if (event.data === 'SKIP_WAITING') self.skipWaiting();
});
// Thông báo đẩy (B26). Nội dung do api mã hoá (RFC 8291), trình duyệt giải mã sẵn; chỉ có chữ, không có dữ liệu nhạy cảm.
self.addEventListener('push', (event) => {
  let data = {};
  try { data = event.data ? event.data.json() : {}; } catch (e) { data = {}; }
  const title = typeof data.title === 'string' && data.title ? data.title : 'Moov App';
  // Chỉ nhận đường dẫn trong chính app: không bao giờ mở URL ngoài từ nội dung thông báo.
  const path = typeof data.url === 'string' && data.url.startsWith('/') && !data.url.startsWith('//') ? data.url : '/';
  event.waitUntil(self.registration.showNotification(title, {
    body: typeof data.body === 'string' ? data.body : '',
    tag: typeof data.tag === 'string' ? data.tag : undefined,
    icon: '/icon-192.png',
    badge: '/icon-192.png',
    data: { url: path },
  }));
});
self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  const target = new URL((event.notification.data && event.notification.data.url) || '/', self.location.origin).href;
  event.waitUntil((async () => {
    const all = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    for (const client of all) {
      if (new URL(client.url).origin !== self.location.origin) continue;
      await client.focus();
      try { await client.navigate(target); } catch (e) { /* trang cũ không điều hướng được: vẫn đã đưa app lên */ }
      return;
    }
    await self.clients.openWindow(target);
  })());
});
// /stage/<phiên bản>/ (trình soạn Sân khấu Khối) bất biến theo phiên bản. Lưu ý: iframe sandbox có origin mờ nên service worker chỉ thấy lần mở trang
// khung (moov.html); JS, ảnh, wasm bên trong do bộ nhớ đệm HTTP lo (immutable, đã đo: mở lần hai chỉ 2/29 request ra mạng). Mất mạng hẳn thì sân khấu
// không mở được từ cache; em vẫn giữ bản nháp trên máy (IndexedDB) và bản đang mở trong bộ nhớ, nên không mất bài, chỉ chưa lưu lên máy chủ.
// /jr/<phiên bản>/ (Sân khấu Bé, J3) cùng cách: khung editor.html qua đây, bundle và hình qua cache HTTP immutable (next.config.mjs).
const cacheable = (url) =>
  url.origin === self.location.origin &&
  (url.pathname.startsWith('/_next/static/') || url.pathname.startsWith('/site/') || url.pathname.startsWith('/runner/') || url.pathname.startsWith('/stage/') || url.pathname.startsWith('/jr/') || /^\\/(icon-|apple-touch-icon|favicon)/.test(url.pathname));
// Cache trước, mạng sau. Chỉ giữ phản hồi 200 cùng origin (api trả 404 cho id không phải audio đọc to); quá AUDIO_MAX_ENTRIES file hay AUDIO_MAX_BYTES byte thì bỏ file giữ lâu nhất.
const audioRequest = (url) => url.origin === self.location.origin && url.pathname.startsWith(AUDIO_PATH);
// Dung lượng một phản hồi đã giữ: Content-Length của api (luôn có); thiếu thì đo blob (hiếm).
async function audioSize(response) {
  const length = Number(response.headers.get('content-length'));
  return Number.isFinite(length) && length > 0 ? length : (await response.clone().blob()).size;
}
async function trimAudio(cache) {
  const keys = await cache.keys();
  const sizes = [];
  let total = 0;
  for (const key of keys) {
    const hit = await cache.match(key);
    const size = hit ? await audioSize(hit) : 0;
    sizes.push(size);
    total += size;
  }
  // keys() theo thứ tự thêm vào: bỏ từ đầu (cũ nhất), luôn giữ file mới nhất.
  let drop = 0;
  while (drop < keys.length - 1 && (keys.length - drop > AUDIO_MAX_ENTRIES || total > AUDIO_MAX_BYTES)) {
    total -= sizes[drop];
    await cache.delete(keys[drop]);
    drop++;
  }
}
async function audioResponse(event, request) {
  const cache = await caches.open(AUDIO_CACHE);
  const hit = await cache.match(request, { ignoreSearch: true });
  if (hit) return hit;
  const response = await fetch(request);
  if (response.ok && response.type === 'basic') {
    event.waitUntil((async () => {
      await cache.put(request, response.clone());
      await trimAudio(cache);
    })().catch(() => {}));
  }
  return response;
}
self.addEventListener('fetch', (event) => {
  const request = event.request;
  if (request.method !== 'GET') return;
  const url = new URL(request.url);
  if (audioRequest(url)) {
    event.respondWith(audioResponse(event, request));
    return;
  }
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
