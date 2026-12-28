'use client';

import { useMutation } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { cancelOrder, type PublicOrder } from './buyApi';

/**
 * "Huỷ đơn" của người mua, chỉ cho đơn mua mới chưa trả (api từ chối đơn nâng cấp và học thử). Hỏi lại trước, và nhắc đừng huỷ khi đã chuyển tiền: tiền đã đi
 * thì huỷ đơn không lấy lại được.
 */
export function CancelOrder({ orderId, token, onCancelled, onFailed, className }: {
  orderId: string;
  token: string;
  onCancelled: (order: PublicOrder) => void;
  /** Đơn đã đổi trạng thái ở nơi khác (vừa được trả...): nơi gọi đọc lại. */
  onFailed?: (error: unknown) => void;
  className: string;
}) {
  const t = useTranslations('buy.cancel');
  const errorText = useErrorMessage();
  const [asking, setAsking] = useState(false);
  const cancel = useMutation({
    mutationFn: () => cancelOrder(orderId, token),
    onSuccess: (order) => {
      setAsking(false);
      onCancelled(order);
    },
    onError: (error) => onFailed?.(error),
  });
  return (
    <>
      <button type="button" onClick={() => { cancel.reset(); setAsking(true); }} className={className}>
        {t('cta')}
      </button>
      {asking ? (
        <ConfirmDialog
          title={t('title')}
          confirmLabel={t('confirm')}
          cancelLabel={t('keep')}
          pending={cancel.isPending}
          error={cancel.isError ? errorText(cancel.error) : null}
          onConfirm={() => cancel.mutate()}
          onCancel={() => setAsking(false)}
        >
          <p>{t('body')}</p>
        </ConfirmDialog>
      ) : null}
    </>
  );
}
