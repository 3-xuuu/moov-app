'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

/** Lỗi tải (mất mạng, api lỗi) kèm nút Thử lại: dùng khi đọc phiên học sinh lỗi, để không hiện form đăng nhập cho em đã đăng nhập. */
export function RetryNotice({ error, onRetry }: { error: unknown; onRetry: () => void }) {
  const t = useTranslations('common');
  const errorText = useErrorMessage();
  return (
    <div className="flex flex-col items-start gap-3">
      <Notice tone="error">{errorText(error)}</Notice>
      <Button onClick={onRetry}>{t('retry')}</Button>
    </div>
  );
}
