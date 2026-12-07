/**
 * Số tiền của một đơn Kim cương để đưa vào `format.number(value, { style: 'currency', currency })`. Api ghi tiền theo đơn vị nhỏ nhất:
 * `amountMinor` là VND x 100 hay cent USD (V81), nên cả hai chia 100; dòng sổ cũ chỉ có `amountVnd`.
 */
export function orderMoney(currency: string | undefined, amountMinor: number | undefined, amountVnd?: number): { value: number; currency: 'VND' | 'USD' } | null {
  const code = currency === 'USD' ? 'USD' : 'VND';
  if (amountMinor != null) return { value: amountMinor / 100, currency: code };
  if (amountVnd != null) return { value: amountVnd, currency: 'VND' };
  return null;
}
