import createNextIntlPlugin from 'next-intl/plugin';

const withNextIntl = createNextIntlPlugin('./src/i18n/request.ts');

/** @type {import('next').NextConfig} */
const nextConfig = {
  reactStrictMode: true,
  // Chạy bằng Docker trên VM (infra/docker-compose.yml), không phải Vercel.
  output: 'standalone',
  // Chỉ dev: `next dev` chặn file /_next/* (JS, HMR) khi trang mở từ host khác localhost, nên trang trung tâm
  // abc.app.localhost không hydrate được. Prod không đọc giá trị này.
  allowedDevOrigins: [`*.${process.env.APP_DOMAIN ?? 'app.localhost'}`, '*.localhost', '*.*.localhost'],
  // Chỉ dev: nút chỉ báo của Next nằm góc dưới trái, đè lên thanh điều hướng và thanh nộp bài ghim đáy của app học sinh
  // trên điện thoại (e2e bấm trúng nó). Lỗi build và runtime vẫn hiện bằng lớp phủ lỗi.
  devIndicators: false,
  // Từ 16.4, `next dev` tự ghi `web/AGENTS.md` cho AI agent. Repo chỉ giữ một bản hướng dẫn ở `AGENTS.md` gốc.
  agentRules: false,
  // Header nền cho MỌI phản hồi, kể cả đường dẫn `proxy.ts` không chạy tới (matcher bỏ qua đường dẫn có dấu chấm, như
  // /t/<slug>/courses/a.b: Next định tuyến thẳng, không có CSP có nonce). Không đặt CSP ở đây: nonce theo từng request nằm ở
  // `proxy.ts`; X-Frame-Options là header khác nên không đụng nhau và chặn nhúng iframe (clickjacking) ở mọi đường dẫn.
  async headers() {
    return [
      {
        // Trừ bộ chạy mã (/runner/*): app nhúng nó trong iframe sandbox (U19), nên khung đó được phép cùng origin và có CSP riêng bên dưới.
        source: '/:path((?!runner/).*)',
        headers: [
          { key: 'X-Frame-Options', value: 'DENY' },
          { key: 'X-Content-Type-Options', value: 'nosniff' },
          { key: 'Referrer-Policy', value: 'strict-origin-when-cross-origin' },
        ],
      },
      {
        // Bộ chạy mã của bài lập trình bằng chữ (B27, U19). `sandbox allow-scripts` cho trang origin mờ (không cookie, không đọc được phản hồi của api Moov); chỉ chạy script
        // cùng origin (+ wasm) và Worker từ blob (Python chạy trong Worker để khung tự dừng được); connect-src 'self' chỉ để tải Pyodide và QuickJS (không có mạng ra ngoài); không ai nhúng được ngoài app cùng origin.
        // Access-Control-Allow-Origin: * vì origin mờ lấy file wasm bằng fetch (CORS); đây là file tĩnh công khai, không có dữ liệu riêng.
        source: '/runner/:path*',
        headers: [
          { key: 'X-Frame-Options', value: 'SAMEORIGIN' },
          { key: 'X-Content-Type-Options', value: 'nosniff' },
          { key: 'Referrer-Policy', value: 'no-referrer' },
          { key: 'Access-Control-Allow-Origin', value: '*' },
          {
            key: 'Content-Security-Policy',
            value: "sandbox allow-scripts; default-src 'none'; script-src 'self' 'wasm-unsafe-eval'; worker-src blob:; connect-src 'self'; frame-ancestors 'self'",
          },
        ],
      },
    ];
  },
  // Chỉ cho dev: ở prod, Caddy chuyển /api/* sang container api trước khi tới Next.
  async rewrites() {
    if (process.env.NODE_ENV === 'production') return [];
    const api = process.env.API_INTERNAL_URL ?? 'http://localhost:8080';
    return [{ source: '/api/:path*', destination: `${api}/api/:path*` }];
  },
};

export default withNextIntl(nextConfig);
