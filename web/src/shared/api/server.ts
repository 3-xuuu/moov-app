import { headers } from 'next/headers';
import { cache } from 'react';
import type { LegalLinks } from '@/shared/ui/LegalLinks';
import { apiFetch } from './apiFetch';
import type { components } from './schema';

/**
 * Server của web chỉ gọi endpoint công khai `/api/public/...` (plan mục 4.4): dữ liệu cần đăng nhập chỉ lấy ở trình
 * duyệt. Gọi thẳng `API_INTERNAL_URL` (container `api` ở prod, localhost:8080 ở dev), kèm `X-Forwarded-Host` để api biết
 * trung tâm, như Caddy gửi.
 */
const API_INTERNAL_URL = process.env.API_INTERNAL_URL ?? 'http://localhost:8080';
const APP_DOMAIN = process.env.APP_DOMAIN ?? 'app.moovpark.com';

export type PublicCenter = components['schemas']['PublicCenterResponse'];

const HEX_COLOR = /^#[0-9a-f]{6}$/i;

/**
 * Trung tâm của slug, null nếu không có (hoặc là trung tâm MOOV). `cache` của React: layout, metadata và page trong
 * cùng một request chỉ gọi api một lần. Không cache giữa các request: chủ trung tâm đổi logo là thấy ngay.
 */
export const getPublicCenter = cache(async (slug: string): Promise<PublicCenter | null> => {
  const res = await apiFetch(`${API_INTERNAL_URL}/api/public/centers/current`, {
    headers: { 'X-Forwarded-Host': `${slug}.${APP_DOMAIN}`, Accept: 'application/json' },
    cache: 'no-store',
    signal: AbortSignal.timeout(5_000),
  });
  if (res.status === 404) return null;
  if (!res.ok) throw new Error(`/api/public/centers/current trả ${res.status}`);
  return (await res.json()) as PublicCenter;
});

/** Màu chính đưa vào CSS variable: chỉ nhận đúng dạng #rrggbb, dù api đã kiểm tra (giá trị đi thẳng vào thuộc tính style). */
export function safeColor(color: string | undefined): string | undefined {
  return color && HEX_COLOR.test(color) ? color : undefined;
}

/** Origin của trang Moov nhìn từ request này: cùng giao thức và cổng, tên miền là APP_DOMAIN. */
export async function moovOrigin(): Promise<string> {
  const origin = new URL(await requestOrigin());
  return `${origin.protocol}//${APP_DOMAIN}${origin.port ? `:${origin.port}` : ''}`;
}

/** Link của các ô đồng ý trên trang trung tâm (xem `shared/ui/LegalLinks.tsx`). */
export async function legalLinks(center: PublicCenter): Promise<LegalLinks> {
  return {
    moovOrigin: await moovOrigin(),
    centerPolicy: center.privacyPolicyUrl ?? (center.hasPrivacyPolicyText ? '/privacy-policy' : null),
  };
}

export type CenterPrivacyPolicy = components['schemas']['PrivacyPolicy'];

/** Chính sách bảo mật riêng của trung tâm (V183), cho trang `/privacy-policy`. */
export async function getPrivacyPolicy(slug: string): Promise<CenterPrivacyPolicy> {
  const res = await apiFetch(`${API_INTERNAL_URL}/api/public/centers/current/privacy-policy`, {
    headers: { 'X-Forwarded-Host': `${slug}.${APP_DOMAIN}`, Accept: 'application/json' },
    cache: 'no-store',
    signal: AbortSignal.timeout(5_000),
  });
  if (!res.ok) throw new Error(`/api/public/centers/current/privacy-policy trả ${res.status}`);
  return (await res.json()) as CenterPrivacyPolicy;
}

/** Một thẻ trung tâm trên danh bạ, đã điền mặc định cho trường api khai là tuỳ chọn (schema sinh ra không đánh dấu bắt buộc). */
/** `country`: mã ISO của quốc gia trung tâm, dịch ra tên bằng `countryName`. */
/** `origin`: origin của app học sinh của trung tâm (không có / cuối): tên miền riêng đã xác minh (C5) nếu có, không thì subdomain; rỗng khi api cũ chưa trả. */
export type DirectoryEntry = { slug: string; origin: string; name: string; logoUrl?: string; primaryColor?: string; description: string; country: string; subjects: string[] };
export type DirectoryPage = { items: DirectoryEntry[]; total: number; size: number; countries: string[]; subjects: string[] };
export type PublicCourseDetail = {
  id: string;
  title: string;
  description?: string | null;
  world?: string | null;
  ageMin?: number | null;
  ageMax?: number | null;
  durationWeeks?: number | null;
  modules?: number;
  lessons?: number;
  activities?: number;
};
export type CenterShopProduct = {
  id: string;
  kind: string;
  name: string;
  description?: string | null;
  durationMonths: number;
  priceVnd: number;
  listPriceVnd?: number | null;
  priceUsdCents?: number | null;
  courses: string[];
  courseDetails?: PublicCourseDetail[];
  aiBuddyIncluded?: boolean;
  aiBuddyDailyCap?: number | null;
  /** Nước mua được gói; null hay vắng là mọi nước. */
  countries?: string[] | null;
};

export type DirectoryQuery = { q?: string; country?: string; subject?: string; page?: number; size?: number };

/**
 * IP của người đang xem trang, để api giới hạn tần suất theo người dùng chứ không theo server của web. Sau Caddy của dự án
 * là `X-Client-IP` (Caddy ghi đè, không giả mạo được). Web chạy sau proxy khác (ví dụ Vercel) thì lấy `X-Real-IP`, rồi địa
 * chỉ cuối của `X-Forwarded-For` (địa chỉ do proxy gần nhất ghi). Không có header nào thì null: api tính theo IP của web.
 */
export function clientIpOf(h: Headers): string | null {
  const forwarded = h.get('x-forwarded-for')?.split(',').pop()?.trim();
  const ip = h.get('x-client-ip') ?? h.get('x-real-ip') ?? forwarded ?? null;
  return ip && /^[0-9a-fA-F:.]{3,45}$/.test(ip) ? ip : null;
}

/**
 * Danh bạ trung tâm công khai (trang trung tâm và sitemap). Gửi lại `X-Client-IP` Caddy đặt cho web (infra/Caddyfile): api giới hạn
 * tần suất theo IP, mà mọi lượt gọi ở đây đều xuất phát từ server của web.
 */
export async function getDirectory(query: DirectoryQuery): Promise<DirectoryPage> {
  const params = new URLSearchParams();
  if (query.q) params.set('q', query.q);
  if (query.country) params.set('country', query.country);
  if (query.subject) params.set('subject', query.subject);
  if (query.page) params.set('page', String(query.page));
  if (query.size) params.set('size', String(query.size));
  const clientIp = clientIpOf(await headers());
  const res = await apiFetch(`${API_INTERNAL_URL}/api/public/directory?${params}`, {
    headers: { 'X-Forwarded-Host': APP_DOMAIN, Accept: 'application/json', ...(clientIp ? { 'X-Client-IP': clientIp } : {}) },
    cache: 'no-store',
    signal: AbortSignal.timeout(5_000),
  });
  if (!res.ok) throw new Error(`/api/public/directory trả ${res.status}`);
  const body = (await res.json()) as components['schemas']['DirectoryPage'];
  const items = (body.items ?? []).flatMap((item) =>
    item.slug && item.name
      ? [{ slug: item.slug, origin: item.origin ?? '', name: item.name, logoUrl: item.logoUrl, primaryColor: item.primaryColor, description: item.description ?? '', country: item.country ?? '', subjects: item.subjects ?? [] }]
      : [],
  );
  return { items, total: body.total ?? items.length, size: body.size || 24, countries: body.countries ?? [], subjects: body.subjects ?? [] };
}

/**
 * Một trung tâm trên danh bạ (trang `/parents/<slug>`), null khi api trả 404: slug lạ, trung tâm chưa bật danh bạ, bị
 * gỡ hay không hoạt động đều như nhau. `cache` của React: metadata và page trong cùng request chỉ gọi api một lần.
 */
export const getDirectoryEntry = cache(async (slug: string): Promise<DirectoryEntry | null> => {
  const clientIp = clientIpOf(await headers());
  const res = await apiFetch(`${API_INTERNAL_URL}/api/public/directory/${encodeURIComponent(slug)}`, {
    headers: { 'X-Forwarded-Host': APP_DOMAIN, Accept: 'application/json', ...(clientIp ? { 'X-Client-IP': clientIp } : {}) },
    cache: 'no-store',
    signal: AbortSignal.timeout(5_000),
  });
  if (res.status === 404) return null;
  if (!res.ok) throw new Error(`/api/public/directory/<slug> trả ${res.status}`);
  const body = (await res.json()) as Partial<DirectoryEntry>;
  if (!body.slug || !body.name) return null;
  return { slug: body.slug, origin: body.origin ?? '', name: body.name, logoUrl: body.logoUrl, primaryColor: body.primaryColor, description: body.description ?? '', country: body.country ?? '', subjects: body.subjects ?? [] };
});

/**
 * Sản phẩm/khoá đang bán của một trung tâm trên danh bạ, cho trang giới thiệu `/parents/<slug>`: gọi api theo slug (không theo Host). `lang` là ngôn ngữ giao diện:
 * tên và mô tả khoá theo tiếng đó (thiếu thì tiếng Anh, rồi chữ gốc, api quyết).
 * Lỗi mạng hay api cũ không có endpoint thì trả rỗng để trang trung tâm vẫn mở bình thường.
 */
export const getCenterShopProducts = cache(async (slug: string, lang: string): Promise<CenterShopProduct[]> => {
  const clientIp = clientIpOf(await headers());
  try {
    const res = await apiFetch(`${API_INTERNAL_URL}/api/public/shop/centers/${encodeURIComponent(slug)}/products?lang=${encodeURIComponent(lang)}`, {
      headers: { 'X-Forwarded-Host': APP_DOMAIN, Accept: 'application/json', ...(clientIp ? { 'X-Client-IP': clientIp } : {}) },
      cache: 'no-store',
      signal: AbortSignal.timeout(5_000),
    });
    if (!res.ok) return [];
    const body = (await res.json()) as CenterShopProduct[];
    return Array.isArray(body) ? body.filter((item) => item.id && item.name && item.kind !== 'TRIAL') : [];
  } catch {
    return [];
  }
});

/**
 * Cách trả tiền trung tâm đang nhận (cùng api với trang mua, trung tâm theo host), để trang khoá nói trước cho phụ huynh. Lỗi thì rỗng: trang không đoán, chỉ dẫn sang trang đăng ký.
 */
export const getCenterPaymentMethods = cache(async (slug: string): Promise<string[]> => {
  const clientIp = clientIpOf(await headers());
  try {
    const res = await apiFetch(`${API_INTERNAL_URL}/api/public/shop/payment-methods`, {
      headers: { 'X-Forwarded-Host': `${slug}.${APP_DOMAIN}`, Accept: 'application/json', ...(clientIp ? { 'X-Client-IP': clientIp } : {}) },
      cache: 'no-store',
      signal: AbortSignal.timeout(5_000),
    });
    if (!res.ok) return [];
    const body: unknown = await res.json();
    return Array.isArray(body) ? body.filter((item): item is string => typeof item === 'string') : [];
  } catch {
    return [];
  }
});

/** Một thẻ khoá của trang tìm khoá (api `GET /api/public/shop/catalog`). Không có tên trung tâm: chỉ hiện ở trang khoá. */
/** `centerOrigin`: như `DirectoryEntry.origin`, rỗng khi api cũ chưa trả. */
export type StoreCourse = {
  centerSlug: string;
  centerOrigin: string;
  courseId: string;
  title: string;
  description: string;
  category: string | null;
  world: string | null;
  ageMin: number | null;
  ageMax: number | null;
  lessons: number;
  imageUrl: string | null;
  priceVnd: number;
  priceUsdCents: number | null;
};
/** `counts`: số khoá của từng phân hệ ở nước đang xem, không theo từ khoá hay phân hệ đang lọc. */
export type Catalog = { items: StoreCourse[]; total: number; size: number; counts: Record<string, number> };
export type CatalogQuery = { category?: string; country?: string; q?: string; page?: number; size?: number; lang: string };

export async function getCatalog(query: CatalogQuery): Promise<Catalog> {
  const params = new URLSearchParams();
  if (query.category) params.set('category', query.category);
  if (query.country) params.set('country', query.country);
  if (query.q) params.set('q', query.q);
  if (query.page) params.set('page', String(query.page));
  if (query.size) params.set('size', String(query.size));
  params.set('lang', query.lang);
  const clientIp = clientIpOf(await headers());
  const res = await apiFetch(`${API_INTERNAL_URL}/api/public/shop/catalog?${params}`, {
    headers: { 'X-Forwarded-Host': APP_DOMAIN, Accept: 'application/json', ...(clientIp ? { 'X-Client-IP': clientIp } : {}) },
    cache: 'no-store',
    signal: AbortSignal.timeout(5_000),
  });
  if (!res.ok) throw new Error(`/api/public/shop/catalog trả ${res.status}`);
  const body = (await res.json()) as components['schemas']['ShopStorePage'];
  const items = (body.items ?? []).flatMap((item) =>
    item.centerSlug && item.courseId && item.title
      ? [{
          centerSlug: item.centerSlug,
          centerOrigin: item.centerOrigin ?? '',
          courseId: item.courseId,
          title: item.title,
          description: item.description ?? '',
          category: item.category ?? null,
          world: item.world ?? null,
          ageMin: item.ageMin ?? null,
          ageMax: item.ageMax ?? null,
          lessons: item.lessons ?? 0,
          imageUrl: item.imageUrl ?? null,
          priceVnd: item.priceVnd ?? 0,
          priceUsdCents: item.priceUsdCents ?? null,
        }]
      : [],
  );
  const counts = Object.fromEntries((body.categories ?? []).map((c) => [c.category ?? '', c.count ?? 0]));
  return { items, total: body.total ?? items.length, size: body.size || 20, counts };
}

export type CatalogLink = { centerSlug: string; courseId: string; category: string | null };

/** Mọi trang khoá đang bán, ở mọi nước: cho sitemap. */
export async function getCatalogLinks(): Promise<CatalogLink[]> {
  const clientIp = clientIpOf(await headers());
  const res = await apiFetch(`${API_INTERNAL_URL}/api/public/shop/catalog/links`, {
    headers: { 'X-Forwarded-Host': APP_DOMAIN, Accept: 'application/json', ...(clientIp ? { 'X-Client-IP': clientIp } : {}) },
    cache: 'no-store',
    signal: AbortSignal.timeout(5_000),
  });
  if (!res.ok) throw new Error(`/api/public/shop/catalog/links trả ${res.status}`);
  const body = (await res.json()) as components['schemas']['ShopStoreLink'][];
  return body.flatMap((link) => (link.centerSlug && link.courseId ? [{ centerSlug: link.centerSlug, courseId: link.courseId, category: link.category ?? null }] : []));
}

export type CourseLanding = {
  id: string;
  title: string;
  description?: string | null;
  world?: string | null;
  ageMin?: number | null;
  ageMax?: number | null;
  durationWeeks?: number | null;
  lessons: number;
  hasCertificate: boolean;
  hasCapstone: boolean;
  chapters: { title: string; lessons: string[] }[];
  products: CenterShopProduct[];
  custom?: LandingCustom;
  /** Nước khoá được hiện và bán; null là mọi nước. */
  countries?: string[] | null;
  /** Slug phân hệ; null với khoá môn tổng hợp. */
  category?: string | null;
  /** Giới thiệu khoá dùng chung với trang trong app (V139); null khi khoá chưa xuất bản. */
  intro?: LandingIntro | null;
};

export type LandingIntro = {
  language?: string | null;
  languages: string[];
  stages: { id: string; title: string; lessons: { id: string; title: string; kind?: string | null; examRole?: string | null; capstone: boolean }[] }[];
  overview: components['schemas']['IntroOverview'];
};

/** Phần riêng của trung tâm trên trang giới thiệu khoá (Studio, V124): mục nào trống thì trang ẩn. */
export type LandingCustom = {
  enabled: boolean;
  intro?: string | null;
  phone?: string | null;
  zaloUrl?: string | null;
  graderName?: string | null;
  graderBio?: string | null;
  testimonials: { quote: string; author: string }[];
  images: Record<string, string>;
};

/**
 * Trang giới thiệu một khoá cho phụ huynh: phần tự dựng từ khoá đã xuất bản (chặng, bài, tuổi) và các gói đang bán. Null CHỈ khi api nói không có khoá: trang
 * trả HTTP 404 thật, nên lỗi tạm thời (quá giờ, 429, 5xx) mà thành null thì công cụ tìm kiếm gỡ mất trang của khoá đang bán.
 */
export const getCourseLanding = cache(async (slug: string, courseId: string, lang?: string): Promise<CourseLanding | null> => {
  const clientIp = clientIpOf(await headers());
  const res = await apiFetch(`${API_INTERNAL_URL}/api/public/shop/centers/${encodeURIComponent(slug)}/courses/${encodeURIComponent(courseId)}/landing${lang ? `?lang=${encodeURIComponent(lang)}` : ''}`, {
    headers: { 'X-Forwarded-Host': APP_DOMAIN, Accept: 'application/json', ...(clientIp ? { 'X-Client-IP': clientIp } : {}) },
    cache: 'no-store',
    signal: AbortSignal.timeout(5_000),
  });
  if (res.status === 404) return null;
  if (!res.ok) throw new Error(`/api/public/shop/centers/<slug>/courses/<khoá>/landing trả ${res.status}`);
  return (await res.json()) as CourseLanding;
});

export type CertificateVerify = components['schemas']['CertificateVerifyView'];

/** Tra chứng chỉ cho trang xác thực công khai (K6). Mã không có hay sai định dạng là null; hạn mức theo IP do api quyết (429 thì lỗi). Không cache: chứng chỉ có thể bị thu hồi bất cứ lúc nào. */
export async function getCertificate(code: string): Promise<CertificateVerify | null | 'limited'> {
  const clientIp = clientIpOf(await headers());
  const res = await apiFetch(`${API_INTERNAL_URL}/api/public/certificates/${encodeURIComponent(code)}`, {
    headers: { 'X-Forwarded-Host': APP_DOMAIN, Accept: 'application/json', ...(clientIp ? { 'X-Client-IP': clientIp } : {}) },
    cache: 'no-store',
    signal: AbortSignal.timeout(5_000),
  });
  if (res.status === 404) return null;
  // Quá hạn mức theo IP (cả phòng máy chung một IP): báo thử lại sau, không để trang lỗi chung.
  if (res.status === 429) return 'limited';
  if (!res.ok) throw new Error(`/api/public/certificates/<code> trả ${res.status}`);
  return (await res.json()) as CertificateVerify;
}

/** Origin của request đang render (giao thức và host người dùng mở), để dựng link sang subdomain trung tâm bằng `centerUrl`. */
export async function requestOrigin(): Promise<string> {
  const h = await headers();
  const host = h.get('x-forwarded-host') ?? h.get('host') ?? APP_DOMAIN;
  const proto = h.get('x-forwarded-proto') ?? (host.includes('localhost') ? 'http' : 'https');
  return `${proto}://${host}`;
}
