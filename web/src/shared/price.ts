/** Nước trả bằng VND; khách ở nước khác thấy giá USD nếu gói có. */
const VND_COUNTRY = 'VN';

/** "$36", "$8.99": một dạng ở mọi ngôn ngữ, vì dạng tiếng Việt của Intl ("36,00 US$") lạ với khách trả USD. */
export function formatUsd(cents: number): string {
  return new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', minimumFractionDigits: cents % 100 === 0 ? 0 : 2 }).format(cents / 100);
}

/** Khách trả USD khi đã biết nước và nước đó không phải Việt Nam. Chưa biết nước thì giữ VND, là giá mọi gói đều có. */
export const paysInUsd = (country: string): boolean => country !== '' && country !== VND_COUNTRY;

type Priced = { priceVnd?: number; priceUsdCents?: number | null };

/**
 * Gói có giá thấp nhất theo loại tiền khách trả (`inUsd`): trả USD thì gói chưa có giá USD xếp sau, vì cổng USD không thu được. Cùng luật với `CourseStoreService.cheapestIn`
 * ở api: không thì thẻ khoá ghi giá của một gói mà trang khoá, trang mua chọn gói khác.
 */
export function cheapestFor<T extends Priced>(inUsd: boolean, products: readonly T[]): T | undefined {
  const usd = (p: T) => (inUsd && p.priceUsdCents ? p.priceUsdCents : Infinity);
  return products.reduce<T | undefined>((best, p) => {
    if (!best) return p;
    if (usd(p) !== usd(best)) return usd(p) < usd(best) ? p : best;
    return (p.priceVnd ?? 0) < (best.priceVnd ?? 0) ? p : best;
  }, undefined);
}

/** Giá USD (cent) để hiện cho khách ở `country`; null là hiện VND, kể cả khi gói chưa có giá USD (api cũng bỏ giá USD của trung tâm chưa có cổng thu USD). */
export function usdFor(country: string, priceUsdCents: number | null | undefined): number | null {
  return paysInUsd(country) && priceUsdCents ? priceUsdCents : null;
}
