import { useTranslations } from 'next-intl';
import { ApiError } from '@/shared/api/http';

/** Câu báo lỗi cho người dùng theo `code` của api (messages: errors.<CODE>), lỗi lạ thì câu chung. */
export function useErrorMessage() {
  const t = useTranslations('errors');
  return (error: unknown): string => {
    if (!(error instanceof ApiError) || !t.has(error.code)) return t('generic');
    // Lỗi của một file trong nhiều file tải lên, hay một chương trong nhiều chương đã chọn: api kèm tên để biết bỏ cái nào.
    const name = error.details.file ?? error.details.chapter;
    // Giới hạn thay đổi theo lượt (ví dụ số ký tự còn lại): api gửi con số trong `details.max`.
    const text = typeof error.details.max === 'number' ? t(error.code, { max: error.details.max }) : t(error.code);
    return typeof name === 'string' ? `${name}: ${text}` : text;
  };
}
