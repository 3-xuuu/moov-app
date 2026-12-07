/**
 * Service worker của app em xuất bản (E2). Đăng ký với scope `/my-apps/<token>` (mỗi app một bản đăng ký, cùng file này), nên KHÔNG đụng
 * `sw.js` của app học sinh (scope `/`, tối đa một service worker mỗi scope; scope dài hơn thắng ở các trang của app).
 *
 * Offline CHỈ cho app LINK. Dấu hiệu duy nhất là `/api/public/apps/<token>` trả 200: endpoint đó chỉ mở được với app LINK, còn app SELF (dữ liệu
 * của một em, cần đăng nhập) thì 404. Bản chụp app (`/api/public/apps/<token>`, ảnh và âm thanh `/media/*`) và trang HTML được giữ trong cache RIÊNG của
 * token; file tĩnh của trang (`/_next/static/`: tên có hash nên không bao giờ cũ) giữ CHUNG cache của token, KHÔNG dùng cache tĩnh theo phiên bản như sw.js chính: deploy mới mà xoá cache tĩnh cũ thì trang đã giữ trỏ tới file không còn ở đâu và app trống khi offline. Mỗi lần mở có mạng, trang và file tĩnh mới của nó được giữ lại cùng nhau. KHÔNG BAO GIỜ cache `/api/student/*` (dữ liệu
 * của em, máy dùng chung trong nhà). Token trả 404 (em gỡ app, đổi link, hay công tắc khẩn tắt LINK) thì xoá hết cache của app đó:
 * app đã cài không giữ lại bản sao đã bị thu hồi.
 * Tra cache bằng `ignoreVary`: bản giữ lúc "làm nóng" và request của app khác `Accept`, mà phản hồi api có `Vary` nên tra thường sẽ trượt. Mạng lỗi thì lấy từ cache; mạng trả lỗi HTTP khác thì giữ nguyên phản hồi đó (cache không che lỗi thật).
 */
export const dynamic = 'force-static';
const SCRIPT = `
const TOKEN = (self.registration.scope.match(/\\/my-apps\\/([0-9a-f]{32})/) || [])[1];
const APP = 'moov-myapp-' + TOKEN;
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    await self.clients.claim();
  })());
});
const staticFile = (url) => url.pathname.startsWith('/_next/static/');
const icon = (url) => url.pathname.startsWith('/app-icons/');
const own = (url) => TOKEN && (url.pathname === '/api/public/apps/' + TOKEN || url.pathname.startsWith('/api/public/apps/' + TOKEN + '/media/'));
self.addEventListener('fetch', (event) => {
  const request = event.request;
  if (request.method !== 'GET' || !TOKEN) return;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;
  if (icon(url)) {
    // Icon có tên cố định (không hash): ưu tiên mạng để icon thay mới không bị kẹt bản cũ, mất mạng thì dùng bản đã giữ.
    event.respondWith((async () => {
      const cache = await caches.open(APP);
      try {
        const response = await fetch(request);
        if (response.ok && response.type === 'basic') event.waitUntil(cache.put(request, response.clone()).catch(() => {}));
        return response;
      } catch (error) {
        const hit = await cache.match(request, { ignoreVary: true });
        if (hit) return hit;
        throw error;
      }
    })());
    return;
  }
  if (staticFile(url)) {
    event.respondWith((async () => {
      const cache = await caches.open(APP);
      const hit = await cache.match(request, { ignoreVary: true });
      if (hit) return hit;
      const response = await fetch(request);
      if (response.ok && response.type === 'basic') event.waitUntil(cache.put(request, response.clone()).catch(() => {}));
      return response;
    })());
    return;
  }
  const page = request.mode === 'navigate' && (url.pathname === '/my-apps/' + TOKEN);
  if (!page && !own(url)) return;
  event.respondWith((async () => {
    const cache = await caches.open(APP);
    try {
      const response = await fetch(request);
      if (response.status === 404 && url.pathname === '/api/public/apps/' + TOKEN) {
        // Thu hồi: xoá cả cache lẫn bản đã giữ của trang.
        await caches.delete(APP);
      } else if (response.ok && response.type === 'basic') {
        // Trang chỉ giữ khi app là LINK (đã có bản chụp trong cache): app SELF không có gì để chạy offline.
        const isApi = !page;
        if (isApi || await cache.match('/api/public/apps/' + TOKEN)) event.waitUntil(cache.put(request, response.clone()).catch(() => {}));
        // Lần đầu mở app LINK: trang HTML đã tải TRƯỚC bản chụp (lúc đó chưa biết app là LINK), nên giữ nốt trang để mở offline được ngay.
        if (url.pathname === '/api/public/apps/' + TOKEN && !(await cache.match('/my-apps/' + TOKEN))) {
          event.waitUntil(fetch('/my-apps/' + TOKEN).then((html) => (html.ok && html.type === 'basic' && !html.redirected ? cache.put('/my-apps/' + TOKEN, html) : undefined)).catch(() => {}));
        }
      }
      // Máy chủ quá tải hay đang triển khai (429 do cả lớp chung một IP, 5xx): có bản đã giữ thì dùng nó như khi mất mạng. 404 vẫn đi thẳng (là thu hồi), 4xx khác cũng vậy.
      if (response.status === 429 || response.status >= 500) {
        const kept = await cache.match(request, { ignoreVary: true });
        if (kept) return kept;
      }
      return response;
    } catch (error) {
      const hit = await cache.match(request, { ignoreVary: true });
      if (hit) return hit;
      throw error;
    }
  })());
});
`;

export function GET() {
  return new Response(SCRIPT, {
    headers: {
      'Content-Type': 'text/javascript; charset=utf-8',
      'Cache-Control': 'no-cache, no-store, must-revalidate',
      // Cho phép đăng ký với scope `/my-apps/<token>`: file nằm ở `/my-apps/sw.js` nên scope tối đa mặc định là `/my-apps/`, đã đủ; header này chỉ nói rõ.
      'Service-Worker-Allowed': '/my-apps/',
    },
  });
}
