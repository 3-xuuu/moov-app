'use client';

import { htmlLang, LOCALE_COOKIE, type Locale } from '@/i18n/config';
import { ERROR_TEXTS, errorLocale } from '@/shared/errorTexts';
import { ErrorScreen } from '@/shared/ui/ErrorScreen';
import './globals.css';

/** Cookie người dùng chọn, rồi ngôn ngữ trình duyệt, cuối cùng tiếng Anh. Lượt dựng ở máy chủ không biết cả hai. */
function browserLocale(): Locale {
  if (typeof document === 'undefined') return 'en';
  const cookie = document.cookie.match(new RegExp(`(?:^|;\\s*)${LOCALE_COOKIE}=([^;]+)`))?.[1];
  return errorLocale(navigator.languages.join(','), cookie);
}

/**
 * Lưới cuối: lỗi của chính layout gốc. Thay cả trang nên tự có `<html>`, `<body>`, và không có next-intl (chữ ở `shared/errorTexts.ts`).
 */
export default function GlobalError({ error }: { error: Error & { digest?: string } }) {
  const locale = browserLocale();
  const texts = ERROR_TEXTS[locale];
  const kind = typeof navigator !== 'undefined' && navigator.onLine === false ? 'offline' : 'error';
  return (
    <html lang={htmlLang(locale)}>
      <body>
        <title>{texts[kind].title}</title>
        <ErrorScreen
          skin="site"
          kind={kind}
          title={texts[kind].title}
          body={texts[kind].body}
          code={texts.code.replace('{code}', error.digest ?? '500')}
          // Layout gốc hỏng thì tải lại cả trang, không chỉ dựng lại.
          action={{ label: texts.retry, onClick: () => window.location.reload() }}
          secondary={{ label: texts.home, href: '/', hard: true }}
        />
      </body>
    </html>
  );
}
