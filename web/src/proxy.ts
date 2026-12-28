import { NextResponse, type NextRequest } from 'next/server';
import { buildCsp } from '@/shared/csp';
import { isLocale, LANG_HEADER, LANG_PARAM, LOCALE_COOKIE, urlLocale, type Locale } from '@/i18n/config';
import { lookupCustomHost } from '@/shared/customHost';
import { SLUG } from '@/shared/slug';

/**
 * Định tuyến theo host (docs/MOOV_APP_GIAI_DOAN_1_PLAN.md mục 4.4):
 *   app.moovpark.com/...         → /platform/...
 *   <slug>.app.moovpark.com/...  → /t/<slug>/...
 *   tên miền riêng đã xác minh   → /t/<slug>/... (C5; hỏi api, nhớ 30 giây; riêng /admin chuyển 308 về subdomain)
 *   host khác                    → 404
 * Đường dẫn nội bộ (/platform, /t) không mở trực tiếp được: mọi request đều bị
 * thêm tiền tố, nên gõ /platform trên subdomain trung tâm sẽ ra 404.
 * Dev: APP_DOMAIN=app.localhost, mở http://app.localhost:3000 và http://abc.app.localhost:3000.
 */
const APP_DOMAIN = process.env.APP_DOMAIN ?? 'app.moovpark.com';

/**
 * Viết lại đường dẫn VÀ gắn Content-Security-Policy có nonce riêng của request. Nonce phải nằm ở header của request (để Next
 * gắn vào script của nó khi render) và ở header của response (để trình duyệt áp dụng). Trang nào cũng render theo request
 * nên nonce dùng được; trang tĩnh hoá sẽ mất script (kiểm tra bằng e2e, xem learning.spec.ts).
 */
function rewriteWithCsp(req: NextRequest, url: URL, admin = false, lang: Locale | null = null): NextResponse {
  const nonce = btoa(crypto.randomUUID());
  // `admin`: khu quản trị của trung tâm (`/admin/...` trên host trung tâm) được tải ảnh xem trước của Pixabay; mọi trang khác thì không.
  const csp = buildCsp(nonce, process.env.NODE_ENV !== 'production', admin);
  const headers = new Headers(req.headers);
  headers.set('Content-Security-Policy', csp);
  // Header nội bộ: chỉ proxy được đặt (xem `LANG_HEADER`).
  headers.delete(LANG_HEADER);
  if (lang) headers.set(LANG_HEADER, lang);
  const res = NextResponse.rewrite(url, { request: { headers } });
  res.headers.set('Content-Security-Policy', csp);
  // Khách chưa chọn ngôn ngữ thì nhớ ngôn ngữ của link, để các trang sau cùng tiếng; đã chọn thì không ghi đè.
  if (lang && !isLocale(req.cookies.get(LOCALE_COOKIE)?.value)) res.cookies.set(LOCALE_COOKIE, lang, { path: '/', maxAge: 31_536_000, sameSite: 'lax' });
  return res;
}

/**
 * Origin người dùng thấy, dựng từ Host của request (như `requestOrigin` ở shared/api/server.ts), không từ `nextUrl`: `nextUrl`
 * có thể mang địa chỉ nội bộ của server thay vì tên miền.
 */
function publicOrigin(req: NextRequest): string {
  const host = req.headers.get('x-forwarded-host') ?? req.headers.get('host') ?? APP_DOMAIN;
  const proto = req.headers.get('x-forwarded-proto') ?? (host.includes('localhost') ? 'http' : 'https');
  return `${proto}://${host}`;
}

/** Có đuôi file ở đoạn cuối ("/site/hero.webp", "/sw.js", "/manifest.webmanifest"): file tĩnh hoặc route tự đọc host. */
const FILE_LIKE = /\.[^/]+$/;

export async function proxy(req: NextRequest) {
  const host = (req.headers.get('host') ?? '').split(':')[0].toLowerCase();
  const url = req.nextUrl.clone();

  // Đường dẫn nội bộ không mở trực tiếp, kể cả khi đoạn cuối có dấu chấm ("/t/abc/courses/a.b" khớp `[courseId]`): trước đây
  // matcher bỏ qua mọi đường dẫn có dấu chấm nên các trang này ra thẳng, không CSP có nonce và không bị chặn theo host.
  if (/^\/(t|platform)(\/|$)/.test(url.pathname)) {
    return new NextResponse(null, { status: 404 });
  }
  // File tĩnh trong public và các route tự đọc host (manifest, sw.js) đi thẳng, như trước.
  if (FILE_LIKE.test(url.pathname)) {
    return NextResponse.next();
  }

  if (host === APP_DOMAIN) {
    // Bảng giá chuyển sang khu trung tâm khi tách hai khu (plan mục "Web công khai"). Chuyển ở đây để trả 308 thật:
    // `permanentRedirect` trong page chỉ ra thẻ meta refresh vì `(site)/loading.tsx` đã bắt đầu stream.
    // Chế độ chưa có backend (`SITE_WITHOUT_API`, xem features/public-site/apiMode.ts): các trang cần api chuyển sang /contact
    // của khu trung tâm thay vì hiện lỗi. Tạm thời (không cache lâu) vì sẽ mở lại khi có api.
    if (process.env.SITE_WITHOUT_API === 'true' && /^\/(register|login|forgot-password|set-password|accept-invite|centers|moov-admin)(\/|$)/.test(url.pathname)) {
      return NextResponse.redirect(`${publicOrigin(req)}/contact?from=educators`, 307);
    }
    if (url.pathname === '/pricing') {
      return NextResponse.redirect(`${publicOrigin(req)}/educators/pricing${url.search}`, 308);
    }
    // `?lang=` chỉ của trang công khai ở trang Moov (config.ts); host trung tâm bên dưới không đọc.
    const lang = urlLocale(url.pathname, url.searchParams.get(LANG_PARAM));
    url.pathname = `/platform${url.pathname}`;
    return rewriteWithCsp(req, url, false, lang);
  }

  const suffix = `.${APP_DOMAIN}`;
  const slug = host.endsWith(suffix) ? host.slice(0, -suffix.length) : '';
  if (SLUG.test(slug)) {
    const admin = /^\/admin(\/|$)/.test(url.pathname);
    url.pathname = `/t/${slug}${url.pathname}`;
    return rewriteWithCsp(req, url, admin);
  }

  // Tên miền riêng của trung tâm (C5): api quyết định host nào là của trung tâm nào (chỉ tên miền đã xác minh, trung tâm ACTIVE).
  const lookup = host === '' || host.endsWith(suffix) ? null : await lookupCustomHost(host);
  // Api chưa trả lời được (khởi động lại, quá tải): 503 để thử lại, không phải 404 mà trình duyệt hay CDN có thể nhớ.
  if (lookup?.status === 'unavailable') return new NextResponse(null, { status: 503, headers: { 'Retry-After': '5', 'Cache-Control': 'no-store' } });
  const custom = lookup?.slug ?? null;
  if (custom && SLUG.test(custom)) {
    // Khu quản trị chỉ ở subdomain: đăng nhập nhân sự và cookie nằm ở tên miền gốc, không đi qua tên miền khác.
    if (/^\/admin(\/|$)/.test(url.pathname)) {
      const port = (req.headers.get('host') ?? '').split(':')[1];
      const target = `${publicOrigin(req).split('//')[0]}//${custom}.${APP_DOMAIN}${port ? `:${port}` : ''}${url.pathname}${url.search}`;
      return NextResponse.redirect(target, 308);
    }
    url.pathname = `/t/${custom}${url.pathname}`;
    return rewriteWithCsp(req, url);
  }

  return new NextResponse(null, { status: 404 });
}

export const config = {
  // /api/* do Caddy chuyển sang container api, không vào Next. Đường dẫn có dấu chấm vẫn vào proxy để chặn /t và /platform.
  matcher: ['/((?!api|_next).*)'],
};
