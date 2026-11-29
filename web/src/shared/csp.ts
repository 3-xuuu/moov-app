/**
 * Content-Security-Policy cho mọi trang web (AGENTS.md, mục Bảo mật; plan mục 4.5). Lý do tồn tại: cookie đăng nhập dùng chung cả
 * tên miền (`.APP_DOMAIN`), nên XSS ở MỘT subdomain trung tâm đọc được API của học sinh và nhân sự. CSP là lớp thứ hai sau việc
 * không bao giờ render HTML do người dùng nhập; nó phải có trước khi bài tập cho phép Markdown, KaTeX và đồ thị.
 *
 * - Script: chỉ file cùng origin và script có nonce của request này (`strict-dynamic`: script đã tin cậy nạp thêm được chunk).
 *   Không `unsafe-inline` cho script; dev cần `unsafe-eval` cho React và HMR.
 * - Style: `unsafe-inline` vì Tailwind, `next/font` và thuộc tính `style` (màu trung tâm, thanh tiến độ) cần; style không chạy
 *   được mã, rủi ro còn lại là rò dữ liệu qua selector, thấp hơn nhiều so với script.
 * - Ảnh, audio: cùng origin (dev) hoặc bucket media (prod, URL ký). Video: chỉ YouTube (nocookie) và Vimeo, khớp `VideoLinks` ở api.
 * - `frame-ancestors 'none'`: không ai nhúng app vào iframe (clickjacking).
 */
const MEDIA_ORIGIN = process.env.MEDIA_ORIGIN ?? 'https://storage.googleapis.com';

export function buildCsp(nonce: string, dev: boolean): string {
  const directives: Record<string, string[]> = {
    'default-src': ["'self'"],
    'script-src': ["'self'", `'nonce-${nonce}'`, "'strict-dynamic'", ...(dev ? ["'unsafe-eval'"] : [])],
    'style-src': ["'self'", "'unsafe-inline'"],
    'img-src': ["'self'", 'data:', 'blob:', MEDIA_ORIGIN],
    'media-src': ["'self'", 'blob:', MEDIA_ORIGIN],
    'font-src': ["'self'"],
    'connect-src': ["'self'", ...(dev ? ['ws:', 'wss:'] : [])],
    // Service worker của app học sinh (`/sw.js`). Phải khai riêng: không có dòng này thì trình duyệt lấy theo `script-src`,
    // mà `strict-dynamic` bỏ qua 'self', nên đăng ký service worker bị chặn.
    'worker-src': ["'self'"],
    'manifest-src': ["'self'"],
    // 'self': iframe sandbox của bộ chạy mã (/runner/frame.html, U19).
    'frame-src': ["'self'", 'https://www.youtube-nocookie.com', 'https://player.vimeo.com'],
    'object-src': ["'none'"],
    'base-uri': ["'self'"],
    'form-action': ["'self'"],
    'frame-ancestors': ["'none'"],
  };
  return Object.entries(directives)
    .map(([name, values]) => `${name} ${values.join(' ')}`)
    .join('; ');
}
