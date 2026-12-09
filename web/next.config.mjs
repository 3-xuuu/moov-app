import { readFileSync } from 'node:fs';
import createNextIntlPlugin from 'next-intl/plugin';

const withNextIntl = createNextIntlPlugin('./src/i18n/request.ts');

// Phiên bản bản build trình soạn Sân khấu Khối (`stage.lock.json`, do `tools/stage-build/build.sh` ghi): nằm trong đường dẫn `/stage/<phiên bản>/` nên đổi bản là đổi URL.
const stageLock = JSON.parse(readFileSync(new URL('./stage.lock.json', import.meta.url), 'utf8'));

// Phiên bản bản build Sân khấu Bé (`jr.lock.json`, `tools/jr-build/build.sh`): nằm trong đường dẫn `/jr/<phiên bản>/` như Sân khấu Khối.
const jrLock = JSON.parse(readFileSync(new URL('./jr.lock.json', import.meta.url), 'utf8'));

/** @type {import('next').NextConfig} */
const nextConfig = {
  reactStrictMode: true,
  env: {
    NEXT_PUBLIC_STAGE_VERSION: stageLock.version,
    // Trang "Giấy phép và mã nguồn" (GPL-3.0): nguồn tương ứng của bản đang chạy (rỗng ở dev) và commit gốc đã ghim.
    NEXT_PUBLIC_STAGE_SOURCE_URL: stageLock.source?.url ?? '',
    NEXT_PUBLIC_STAGE_UPSTREAM: `${stageLock.upstream.url}/tree/${stageLock.upstream.commit}`,
    NEXT_PUBLIC_JR_VERSION: jrLock.version,
  },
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
        // Trừ bộ chạy mã (/runner/*), trình soạn khối (/stage/*) và Sân khấu Bé (/jr/*): app nhúng chúng trong iframe sandbox (U19, S2, J2), nên các khung đó được phép cùng origin và có CSP riêng bên dưới.
        source: '/:path((?!runner/|stage/|jr/).*)',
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
      {
        // Trình soạn Sân khấu Khối (TurboWarp tự host, Nhóm 9 S2; `public/stage/<phiên bản>/`, sinh bởi `scripts/copy-stage.mjs`). Cùng cách cách ly như bộ chạy mã: `sandbox allow-scripts` (origin
        // mờ: không cookie, không chạm được trang cha hay api Moov), mọi nguồn chỉ 'self'/blob/data, KHÔNG có mạng ra ngoài (connect-src không có host nào), không camera hay micro.
        // 'unsafe-eval' là BẮT BUỘC: trình biên dịch của TurboWarp sinh JS bằng `new Function()` lúc chạy (S0 đo: bỏ nó thì không chạy gì); chấp nhận được chỉ vì khung có origin mờ. Không ai nhúng được ngoài app cùng origin.
        // Access-Control-Allow-Origin: * vì origin mờ lấy font và ảnh bằng fetch (CORS); toàn file tĩnh công khai. Đường dẫn có phiên bản nên cache vĩnh viễn.
        source: '/stage/:path*',
        headers: [
          { key: 'X-Frame-Options', value: 'SAMEORIGIN' },
          { key: 'X-Content-Type-Options', value: 'nosniff' },
          { key: 'Referrer-Policy', value: 'no-referrer' },
          { key: 'Access-Control-Allow-Origin', value: '*' },
          { key: 'Cache-Control', value: 'public, max-age=31536000, immutable' },
          {
            key: 'Content-Security-Policy',
            value:
              "sandbox allow-scripts; default-src 'none'; script-src 'self' 'unsafe-eval' 'wasm-unsafe-eval'; worker-src blob:; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; media-src 'self' data: blob:; font-src 'self' data: blob:; connect-src 'self' blob: data:; frame-ancestors 'self'",
          },
        ],
      },
      {
        // Sân khấu Bé (ScratchJr gốc, Nhóm 10 J2; `public/jr/<phiên bản>/`, sinh bởi `scripts/copy-jr.mjs`). Cùng cách cách ly như /stage/: `sandbox allow-scripts` (origin mờ), nguồn chỉ 'self'/data/blob,
        // KHÔNG có mạng ra ngoài. Khác /stage/: không `unsafe-eval` và không script inline (patch 0006 của jr-build bỏ cả hai; `verify-dist.mjs` kiểm). Access-Control-Allow-Origin: * vì origin mờ lấy ảnh `crossOrigin`, âm thanh và JSON bằng fetch/XHR (CORS);
        // toàn file tĩnh công khai. Loại file (svg, wav, mp3, json, png, ttf) do Next phát theo đuôi; `nosniff` giữ đúng loại đó. Đường dẫn có phiên bản nên cache vĩnh viễn.
        source: '/jr/:path*',
        headers: [
          { key: 'X-Frame-Options', value: 'SAMEORIGIN' },
          { key: 'X-Content-Type-Options', value: 'nosniff' },
          { key: 'Referrer-Policy', value: 'no-referrer' },
          { key: 'Access-Control-Allow-Origin', value: '*' },
          { key: 'Cache-Control', value: 'public, max-age=31536000, immutable' },
          {
            key: 'Content-Security-Policy',
            value:
              "sandbox allow-scripts; default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; media-src 'self' data: blob:; font-src 'self' data:; connect-src 'self' data: blob:; frame-ancestors 'self'",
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
