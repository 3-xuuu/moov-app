import { htmlLang, type Locale } from '@/i18n/config';
import { ERROR_TEXTS } from './errorTexts';

/** Không script, không ảnh, không gọi ra ngoài: chỉ CSS viết trong trang. */
export const STATIC_ERROR_CSP = "default-src 'none'; style-src 'unsafe-inline'";

const escape = (text: string) => text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');

/**
 * Trang HTML tĩnh `proxy.ts` trả khi không dựng được app: host lạ (404) và api chưa trả lời (503, tự tải lại sau 5 giây). Màu chép từ `--site-*` của
 * `globals.css` vì trang này không có stylesheet của app. `moovUrl`: trang tìm khoá, cho host lạ.
 */
export function staticErrorPage(kind: 'noCenter' | 'updating', locale: Locale, moovUrl: string): string {
  const texts = ERROR_TEXTS[locale];
  const { title, body } = texts[kind];
  const updating = kind === 'updating';
  // `href=""` là chính địa chỉ đang mở: bấm là tải lại, không cần script.
  const [href, label] = updating ? ['', texts.reload] : [moovUrl, texts.findCenter];
  return `<!doctype html>
<html lang="${htmlLang(locale)}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
${updating ? '<meta http-equiv="refresh" content="5">\n' : ''}<title>${escape(title)}</title>
<style>
body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#fff;color:#0b2551;font:16px/1.5 system-ui,-apple-system,"Segoe UI",sans-serif;text-align:center}
main{max-width:28rem;padding:2rem 1rem}
h1{font-size:1.5rem;line-height:1.3;margin:0 0 .75rem}
p{margin:0 0 1.5rem}
a{display:inline-flex;align-items:center;justify-content:center;min-height:44px;padding:0 1.5rem;border-radius:10px;background:#f58440;color:#0b1f44;font-weight:700;text-decoration:none}
a:focus-visible{outline:3px solid #074694;outline-offset:3px}
small{display:block;margin-top:1.5rem;color:#5b6478}
</style>
</head>
<body>
<main>
<h1>${escape(title)}</h1>
<p>${escape(body)}</p>
<a href="${escape(href)}">${escape(label)}</a>
<small>${escape(texts.code.replace('{code}', updating ? '503' : '404'))}</small>
</main>
</body>
</html>
`;
}
