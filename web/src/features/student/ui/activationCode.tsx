'use client';

import { useTranslations } from 'next-intl';
import { isApiError } from '@/shared/api/http';
import { cleanCode, groupCode } from '@/shared/passCode';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

/** Phần dùng chung của hai màn nhận mã thẻ: kích hoạt (đã đăng nhập) và tạo tài khoản bằng mã (bé không có email). */

/** Chữ hoa, bỏ gạch và khoảng trắng, tối đa 16 ký tự; hiện lại dạng XXXX-XXXX-XXXX-XXXX cho dễ đối chiếu với thẻ. */
export const formatCode = (raw: string): string => groupCode(cleanCode(raw));

/** Lỗi đoán mã của api: có tiêu đề riêng trong khung đỏ (V3-05). Lỗi khác chỉ hiện câu của api. */
const CODE_ERRORS = ['CODE_INVALID', 'CODE_ALREADY_USED', 'CODE_CANCELLED', 'CODE_EXPIRED', 'ACTIVATION_LOCKED'] as const;

export type CodeErrorName = (typeof CODE_ERRORS)[number];

export const codeErrorOf = (error: unknown): CodeErrorName | undefined => CODE_ERRORS.find((name) => isApiError(error, name));

export function CodeErrorBox({ name, error }: { name: CodeErrorName; error: unknown }) {
  const t = useTranslations('student.activate');
  const errorText = useErrorMessage();
  return (
    <div role="alert" className="rounded-2xl border-2 border-negative bg-pill-negative-bg px-4 py-3 text-pill-negative-ink">
      <p className="font-display text-lg font-bold">{t(`errorTitle.${name}`)}</p>
      <p className="mt-0.5 text-[15px]">{errorText(error)}</p>
    </div>
  );
}

/** Mã đã điền sẵn từ link QR, chỉ để đối chiếu với thẻ. */
export function ReadyCode({ code }: { code: string }) {
  const t = useTranslations('student.activate');
  return (
    <div>
      <p className="font-display text-[15px] font-semibold text-site-text-2">{t('codeReady')}</p>
      <p className="num sr-only">{groupCode(code)}</p>
      <p aria-hidden="true" className="num mt-2 flex gap-2">
        {groupCode(code)
          .split('-')
          .map((part, index) => (
            <span key={`group-${index * 4}`} className="grid h-11 min-w-0 flex-1 place-items-center rounded-xl border-2 border-site-lift bg-site-paper-2 font-display text-lg font-bold tracking-[0.08em]">
              {part}
            </span>
          ))}
      </p>
    </div>
  );
}
