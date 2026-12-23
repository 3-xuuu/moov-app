'use client';

import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { AI_TYPES } from './aiGenerate';

/** Mã lỗi "AI soạn mãi không ra bài hợp lệ ở dạng này": đổi dạng bài là cách sửa hợp lý nhất. */
export const TYPE_ERRORS: readonly string[] = ['ACTIVITY_GENERATION_INVALID', 'INVALID_OUTPUT'];

/** Bài lỗi còn soạn lại được: `retryTypes` là các dạng api cho đổi sang (theo môn và loại bài học). */
type Retryable = { index: number; type: string; retryTypes?: string[] };

/**
 * Dạng bài giáo viên chọn lại cho từng bài lỗi trước khi bấm "Soạn lại". Khoá theo cả mã job: mở job khác thì không dính lựa chọn cũ.
 * Lựa chọn trùng dạng hiện tại (hay đã đổi xong) không gửi lên.
 */
export function useRetryTypes(jobId: string | null) {
  const [picked, setPicked] = useState<Record<string, string>>({});
  const key = (index: number) => `${jobId ?? ''}:${index}`;
  const typeOf = (item: Retryable) => {
    const type = picked[key(item.index)];
    return type && item.retryTypes?.includes(type) ? type : item.type;
  };
  return {
    typeOf,
    pick: (index: number, type: string) => setPicked((current) => ({ ...current, [key(index)]: type })),
    /** Phần `types` của yêu cầu soạn lại: chỉ các bài thật sự đổi dạng; không có bài nào thì `undefined`. */
    changes: (items: Retryable[]): Record<number, string> | undefined => {
      const changed = items.filter((item) => typeOf(item) !== item.type).map((item) => [item.index, typeOf(item)] as const);
      return changed.length > 0 ? Object.fromEntries(changed) : undefined;
    },
  };
}

/** Ô đổi dạng của một bài lỗi. Không có dạng nào khác để đổi thì không hiện. */
export function RetryTypeSelect({ item, name, value, disabled, onChange }: { item: Retryable; /** Tên bài, cho trình đọc màn hình. */ name: string; value: string; disabled?: boolean; onChange: (type: string) => void }) {
  const t = useTranslations('centerAdmin.aiGenerate');
  const tType = useTranslations('centerAdmin.activityType');
  const types = AI_TYPES.filter((type) => type === item.type || item.retryTypes?.includes(type));
  if (types.length < 2) return null;
  return (
    <select
      aria-label={t('retryType', { name })}
      value={value}
      disabled={disabled}
      onChange={(event) => onChange(event.target.value)}
      className="h-10 min-w-0 max-w-full rounded-[var(--radius-control)] border border-control bg-surface px-2 text-sm outline-none focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent disabled:opacity-60"
    >
      {types.map((type) => (
        <option key={type} value={type}>
          {tType(type)}
        </option>
      ))}
    </select>
  );
}
