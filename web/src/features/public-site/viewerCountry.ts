import { cookies, headers } from 'next/headers';
import { COUNTRY_CODES } from '@/shared/countries';
import { COUNTRY_COOKIE } from './countryCookie';

function valid(code: string | undefined): string {
  const upper = code?.trim().toUpperCase() ?? '';
  return COUNTRY_CODES.includes(upper) ? upper : '';
}

/**
 * Nước của khách lúc render ở server: `?country=` trên URL (link chia sẻ), rồi lựa chọn đã nhớ, rồi vùng trong `Accept-Language`. Rỗng là
 * chưa biết: chỉ thấy khoá bán ở mọi nước, và trình duyệt đoán theo múi giờ (`CountryPicker`).
 */
export async function viewerCountry(param: string | undefined): Promise<string> {
  const fromUrl = valid(param);
  if (fromUrl) return fromUrl;
  const saved = valid((await cookies()).get(COUNTRY_COOKIE)?.value);
  if (saved) return saved;
  for (const part of ((await headers()).get('accept-language') ?? '').split(',')) {
    const region = valid(/^\s*[a-z]{2,3}-([a-z]{2})\b/i.exec(part)?.[1]);
    if (region) return region;
  }
  return '';
}
