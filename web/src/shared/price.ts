/** Nước trả bằng VND; khách ở nước khác thấy giá USD nếu gói có. */
const VND_COUNTRY = 'VN';

/** "$36", "$8.99": một dạng ở mọi ngôn ngữ, vì dạng tiếng Việt của Intl ("36,00 US$") lạ với khách trả USD. */
export function formatUsd(cents: number): string {
  return new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', minimumFractionDigits: cents % 100 === 0 ? 0 : 2 }).format(cents / 100);
}

/** Khách trả USD khi đã biết nước và nước đó không phải Việt Nam. Chưa biết nước thì giữ VND, là giá mọi gói đều có. */
export const paysInUsd = (country: string): boolean => country !== '' && country !== VND_COUNTRY;

/** Giá USD (cent) để hiện cho khách ở `country`; null là hiện VND, kể cả khi trung tâm chưa đặt giá USD cho gói. */
export function usdFor(country: string, priceUsdCents: number | null | undefined): number | null {
  return paysInUsd(country) && priceUsdCents ? priceUsdCents : null;
}
