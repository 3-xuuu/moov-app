'use client';

import { useTranslations } from 'next-intl';
import { Notice } from '@/shared/ui/Notice';

/** Không hỏi được ai đang đăng nhập nên chưa cho trả tiền: em có thể đã có khoá này. */
export function SessionUnknown({ onRetry }: { onRetry: () => void }) {
  const t = useTranslations('buy');
  return (
    <div className="flex flex-col items-start gap-1">
      <Notice tone="error">{t('session.unknown')}</Notice>
      <button type="button" onClick={onRetry} className="h-11 rounded-xl px-4 font-semibold text-site-navy underline focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy">
        {t('retry')}
      </button>
    </div>
  );
}
