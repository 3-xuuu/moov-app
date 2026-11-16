import createNextIntlPlugin from 'next-intl/plugin';

const withNextIntl = createNextIntlPlugin('./src/i18n/request.ts');

/** @type {import('next').NextConfig} */
const nextConfig = {
  reactStrictMode: true,
  // Chạy bằng Docker trên VM (infra/docker-compose.yml), không phải Vercel.
  output: 'standalone',
  // Chỉ dev: `next dev` chặn file /_next/* (JS, HMR) khi trang mở từ host khác localhost, nên trang trung tâm
  // abc.app.localhost không hydrate được. Prod không đọc giá trị này.
  allowedDevOrigins: [`*.${process.env.APP_DOMAIN ?? 'app.localhost'}`],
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
        source: '/:path*',
        headers: [
          { key: 'X-Frame-Options', value: 'DENY' },
          { key: 'X-Content-Type-Options', value: 'nosniff' },
          { key: 'Referrer-Policy', value: 'strict-origin-when-cross-origin' },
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
