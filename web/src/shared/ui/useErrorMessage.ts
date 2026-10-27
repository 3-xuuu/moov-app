import { useTranslations } from 'next-intl';
import { ApiError } from '@/shared/api/http';

/** Câu báo lỗi cho người dùng theo `code` của api (messages: errors.<CODE>), lỗi lạ thì câu chung. */
export function useErrorMessage() {
  const t = useTranslations('errors');
  return (error: unknown): string => {
    if (error instanceof ApiError && t.has(error.code)) return t(error.code);
    return t('generic');
  };
}
