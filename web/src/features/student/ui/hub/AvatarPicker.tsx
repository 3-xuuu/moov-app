'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useId } from 'react';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { AVATAR_KEYS, avatarImage } from './avatars';
import { useAvatar } from './gamification';
import { FOCUS } from './styles';

/**
 * Chọn avatar miễn phí: sáu hình có sẵn, bấm là lưu ngay, không cần cấp độ hay mua. Nhóm nút chọn một (radiogroup), mỗi ô tối thiểu 64px, nút đang chọn có viền và dấu tick (không chỉ dựa vào màu).
 * Đổi lúc nào cũng được; trang phục mua ở Cửa hàng vẫn phủ lên avatar khi em mặc.
 */
export function AvatarPicker({ current }: { current: string | null | undefined }) {
  const t = useTranslations('student.avatar');
  const errorText = useErrorMessage();
  const { mutate, isPending, isError, error, variables } = useAvatar();
  const labelId = useId();
  const shown = isPending && variables ? variables : current;
  return (
    <div className="flex flex-col gap-2">
      <p id={labelId} className="font-display text-base font-bold text-site-ink">
        {t('label')}
      </p>
      <div role="radiogroup" aria-labelledby={labelId} className="grid grid-cols-3 gap-3 sm:grid-cols-6">
        {AVATAR_KEYS.map((key, index) => {
          const on = key === shown;
          return (
            <button
              key={key}
              type="button"
              role="radio"
              aria-checked={on}
              aria-label={t('option', { n: index + 1 })}
              onClick={() => {
                if (!on && !isPending) mutate(key);
              }}
              className={`relative aspect-square min-h-16 touch-manipulation rounded-full border-4 p-0.5 transition-transform active:scale-95 motion-reduce:transition-none ${FOCUS} ${on ? 'border-site-orange' : 'border-transparent hover:border-site-lift'}`}
            >
              <img src={avatarImage(key) ?? ''} alt="" width={96} height={96} className="size-full rounded-full object-cover" />
              {on ? (
                <span aria-hidden="true" className="absolute -right-1 -bottom-1 grid size-6 place-items-center rounded-full bg-site-orange text-xs font-bold text-white">
                  ✓
                </span>
              ) : null}
            </button>
          );
        })}
      </div>
      {isError ? <Notice tone="error">{errorText(error)}</Notice> : null}
    </div>
  );
}
