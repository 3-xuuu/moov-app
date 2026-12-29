'use client';

import { useTranslations } from 'next-intl';
import type { ReactNode } from 'react';
import { ApiError } from '@/shared/api/http';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { COMPOSE_MESSAGES, useAudienceCount, type CenterAudience, type ComposeArea, type MoovAudience } from '../api';

/**
 * Hộp xác nhận trước khi gửi: hỏi api đúng số người của đối tượng đang chọn. Đang đếm, đếm lỗi hay không có ai thì chưa gửi được.
 *
 * @param describe phần nói AI sẽ nhận, chỉ dựng khi đã có số
 * @param empty câu giải thích khi không có ai nhận
 */
export function SendDialog({
  area,
  audience,
  confirmLabel,
  describe,
  empty,
  children,
  pending,
  error,
  onConfirm,
  onCancel,
}: {
  area: ComposeArea;
  audience: CenterAudience | MoovAudience;
  confirmLabel: (recipients: number) => string;
  describe: (recipients: number, centers: number) => ReactNode;
  empty: string;
  /** Chữ sắp gửi, để đọc lại lần cuối. */
  children: ReactNode;
  pending: boolean;
  error: unknown;
  onConfirm: () => void;
  onCancel: () => void;
}) {
  const t = useTranslations(COMPOSE_MESSAGES[area]);
  const { ready, recipients, centers, query } = useAudienceCount(area, audience);
  // Mất mạng hay api lỗi: không biết bản đó đã vào chưa. Bấm lại vẫn an toàn vì giữ nguyên mã của nội dung.
  const unsure = error instanceof ApiError && (error.status === 0 || error.status >= 500);
  return (
    <ConfirmDialog
      title={t('dialog.title')}
      confirmVariant="primary"
      confirmLabel={recipients ? confirmLabel(recipients) : t('dialog.confirm')}
      cancelLabel={t('dialog.cancel')}
      pending={pending}
      confirmDisabled={!ready || recipients === 0}
      error={error}
      onConfirm={onConfirm}
      onCancel={onCancel}
    >
      <div role="status" className="flex flex-col gap-2">
        {query.isError ? null : !ready ? (
          <p className="text-muted">{t('dialog.counting')}</p>
        ) : recipients === 0 ? (
          <Notice tone="warning">{empty}</Notice>
        ) : (
          describe(recipients ?? 0, centers ?? 0)
        )}
      </div>
      {query.isError && !query.isFetching ? <LoadError error={query.error} onRetry={() => void query.refetch()} /> : null}
      {query.isError && query.isFetching ? <p className="text-muted">{t('dialog.counting')}</p> : null}
      <div className="max-h-48 overflow-y-auto rounded-[var(--radius-control)] bg-raised px-3 py-2 [overflow-wrap:anywhere]" tabIndex={0} role="group" aria-label={t('dialog.message')}>
        {children}
      </div>
      {unsure ? <p className="text-sm text-muted">{t('dialog.unsure')}</p> : null}
    </ConfirmDialog>
  );
}
