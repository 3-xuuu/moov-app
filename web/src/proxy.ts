import { NextResponse, type NextRequest } from 'next/server';

/**
 * Định tuyến theo host (docs/MOOV_APP_GIAI_DOAN_1_PLAN.md mục 4.4):
 *   app.moovpark.com/...         → /platform/...
 *   <slug>.app.moovpark.com/...  → /t/<slug>/...
 *   host khác                    → 404
 * Đường dẫn nội bộ (/platform, /t) không mở trực tiếp được: mọi request đều bị
 * thêm tiền tố, nên gõ /platform trên subdomain trung tâm sẽ ra 404.
 * Dev: APP_DOMAIN=app.localhost, mở http://app.localhost:3000 và http://abc.app.localhost:3000.
 */
const APP_DOMAIN = process.env.APP_DOMAIN ?? 'app.moovpark.com';

// Trùng ck_centers_slug trong api/src/main/resources/db/migration/V1__core_schema.sql.
const SLUG = /^[a-z0-9][a-z0-9-]{1,38}[a-z0-9]$/;

export function proxy(req: NextRequest) {
  const host = (req.headers.get('host') ?? '').split(':')[0].toLowerCase();
  const url = req.nextUrl.clone();

  if (host === APP_DOMAIN) {
    url.pathname = `/platform${url.pathname}`;
    return NextResponse.rewrite(url);
  }

  const suffix = `.${APP_DOMAIN}`;
  const slug = host.endsWith(suffix) ? host.slice(0, -suffix.length) : '';
  if (SLUG.test(slug)) {
    url.pathname = `/t/${slug}${url.pathname}`;
    return NextResponse.rewrite(url);
  }

  return new NextResponse(null, { status: 404 });
}

export const config = {
  // /api/* do Caddy chuyển sang container api, không vào Next.
  matcher: ['/((?!api|_next|.*\\..*).*)'],
};
