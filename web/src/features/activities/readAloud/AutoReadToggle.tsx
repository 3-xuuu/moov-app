'use client';

import { useTranslations } from 'next-intl';
import { FOCUS } from '@/features/student/ui/hub/styles';
import { setAutoRead, useAutoRead } from './readAloud';

/**
 * Nút tắt, bật "tự đọc" cho cả app (nhớ trên máy này). Hiện một lần ở đầu mỗi đề có đọc to. Công tắc có TÊN cố định ("Tự đọc"), trạng thái chỉ ở `aria-checked`; chữ Bật/Tắt là
 * nhãn thấy được riêng (ẩn với trình đọc màn hình, vì `aria-checked` đã báo).
 */
export function AutoReadToggle({ large = false }: { /** Cỡ 48px cho màn của bé (bài dẫn chuyện); mặc định 36px. */ large?: boolean }) {
  const t = useTranslations('student.learn.readAloud');
  const on = useAutoRead();
  return (
    <button
      type="button"
      role="switch"
      aria-checked={on}
      aria-label={t('autoLabel')}
      onClick={() => setAutoRead(!on)}
      className={`inline-flex ${large ? 'h-12' : 'h-9'} touch-manipulation items-center gap-2 rounded-full border-2 border-site-lift bg-white px-3 text-[13px] font-semibold text-site-ink ${FOCUS}`}
    >
      <span aria-hidden="true">{t('autoLabel')}</span>
      <span aria-hidden="true" className={on ? 'text-site-cyan-ink' : 'text-site-muted'}>
        {on ? t('autoOn') : t('autoOff')}
      </span>
    </button>
  );
}
