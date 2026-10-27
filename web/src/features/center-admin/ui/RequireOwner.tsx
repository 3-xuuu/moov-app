'use client';

import { useTranslations } from 'next-intl';
import type { ReactNode } from 'react';
import { Notice } from '@/shared/ui/Notice';
import { useAdminSession } from './AdminContext';

/**
 * Màn hình chỉ dành cho chủ trung tâm. Menu đã ẩn mục này với giáo viên, nhưng giáo viên vẫn có thể gõ thẳng địa chỉ:
 * báo rõ thay vì để từng khối báo lỗi 403. Quyền thật vẫn do api kiểm tra.
 */
export function RequireOwner({ children }: { children: ReactNode }) {
  const t = useTranslations('errors');
  const session = useAdminSession();
  if (session.role !== 'OWNER') {
    return (
      <div className="max-w-[420px]">
        <Notice tone="error">{t('FORBIDDEN')}</Notice>
      </div>
    );
  }
  return children;
}
