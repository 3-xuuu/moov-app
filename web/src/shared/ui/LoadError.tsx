'use client';

import { useTranslations } from 'next-intl';
import type { ReactNode } from 'react';
import { Button } from './Button';
import { ErrorActionButton, ErrorBody, useErrorAction } from './ErrorNotice';
import { Notice } from './Notice';

/**
 * Lỗi TẢI dữ liệu của cả một khối (`query.isError`): đứng vào chỗ của khối đó, cùng nội dung với `ErrorNotice` và LUÔN có nút Thử lại.
 * @param onRetry tải lại mọi query của khối (`query.refetch()`)
 * @param className khoảng cách của khối (ví dụ `px-5 pb-5`, `max-w-[420px]`)
 */
export function LoadError({ error, onRetry, message, children, className = '' }: { error: unknown; onRetry: () => void; message?: ReactNode; children?: ReactNode; className?: string }) {
  const t = useTranslations('common');
  const action = useErrorAction(error, false);
  return (
    <div className={`flex flex-col items-start gap-3 ${className}`}>
      <Notice tone="error">
        <ErrorBody error={error} message={message} action={action}>
          {children}
        </ErrorBody>
      </Notice>
      <div className="flex flex-wrap items-center gap-2">
        <Button className="min-h-11" onClick={onRetry}>
          {t('retry')}
        </Button>
        <ErrorActionButton action={action} />
      </div>
    </div>
  );
}
