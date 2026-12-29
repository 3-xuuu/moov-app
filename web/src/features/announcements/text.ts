/**
 * Đếm và kiểm chữ của thông báo tự soạn GIỐNG `AnnouncementText` của api (đổi một bên thì đổi bên kia): xuống dòng là một ký tự, cắt khoảng
 * trắng hai đầu, đếm theo code point (một emoji đơn là 1). Link, email, số điện thoại trong chữ của trung tâm chỉ api kiểm, không chép sang đây.
 */
export const TITLE_LIMITS = { min: 3, max: 80 } as const;
export const BODY_LIMITS = { min: 3, max: 500 } as const;

// Đúng tập `[\p{Z}\s]` của Java (`\s` ở đó chỉ gồm khoảng trắng ASCII): `\s` của JS rộng hơn (có U+FEFF, api coi là ký tự cấm).
const EDGE_SPACE = /^[\p{Z}\t\n\v\f\r]+|[\p{Z}\t\n\v\f\r]+$/gu;
/** Ký tự điều khiển, ký tự định dạng (đảo chiều chữ, khoảng trắng không độ rộng...), ngắt dòng lạ: api từ chối, trừ xuống dòng và U+200D ghép emoji. */
const FORBIDDEN = /[\p{Cc}\p{Cf}\p{Cs}\p{Zl}\p{Zp}]/u;

export function cleanText(raw: string): string {
  return raw.replace(/\r\n?/g, '\n').replace(EDGE_SPACE, '');
}

export function textLength(raw: string): number {
  return [...cleanText(raw)].length;
}

export type TextProblem = 'short' | 'long' | 'chars' | 'letters';

export function textProblem(raw: string, { min, max }: { min: number; max: number }): TextProblem | null {
  const text = cleanText(raw);
  const length = [...text].length;
  if (length < min) return 'short';
  if (length > max) return 'long';
  if (FORBIDDEN.test(text.replace(/[\n\u200D]/g, ''))) return 'chars';
  return /[\p{L}\p{N}]/u.test(text) ? null : 'letters';
}
