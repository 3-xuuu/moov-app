'use client';

import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { api, isApiError } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { LinkButton } from '@/shared/ui/LinkButton';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

/**
 * Lỗi của API học bài, một chỗ chung (AGENTS.md, mục Giao diện): 409 OTHER_DEVICE_ACTIVE hỏi "Học trên máy này?" rồi gọi
 * `claim`; máy chưa đăng ký và khoá hết hạn dẫn về trang có hướng giải quyết; lỗi khác là câu báo theo `code`.
 * `onResolved` chạy sau khi đổi máy xong, để màn hình tải lại.
 */
export function StudentError({ error, onResolved }: { error: unknown; onResolved?: () => void }) {
  const t = useTranslations('student.learn.error');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const claim = useMutation({
    mutationFn: () => api.post<void>('/api/student/devices/current/claim'),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['student'] });
      onResolved?.();
    },
  });

  if (isApiError(error, 'OTHER_DEVICE_ACTIVE')) {
    return (
      <div className="flex flex-col gap-3">
        <Notice tone="info">{t('otherDevice')}</Notice>
        {claim.isError ? <Notice tone="error">{errorText(claim.error)}</Notice> : null}
        <Button variant="primary" className="h-12 self-start" pending={claim.isPending} onClick={() => claim.mutate()}>
          {t('claim')}
        </Button>
      </div>
    );
  }
  if (isApiError(error, 'DEVICE_NOT_REGISTERED')) {
    return (
      <div className="flex flex-col gap-3">
        <Notice tone="info">{errorText(error)}</Notice>
        <LinkButton href="/me" className="self-start">
          {t('toDevices')}
        </LinkButton>
      </div>
    );
  }
  if (isApiError(error, 'ENROLLMENT_EXPIRED')) {
    return (
      <div className="flex flex-col gap-3">
        <Notice tone="info">{errorText(error)}</Notice>
        <LinkButton href="/activate" className="self-start">
          {t('renew')}
        </LinkButton>
      </div>
    );
  }
  return <Notice tone="error">{errorText(error)}</Notice>;
}
