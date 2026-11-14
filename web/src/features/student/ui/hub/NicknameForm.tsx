'use client';

import { useTranslations } from 'next-intl';
import { useId, useState, type FormEvent } from 'react';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useNickname } from './gamification';
import { BTN_NAVY, KID_INPUT } from './styles';

/**
 * Đặt hoặc đổi biệt danh. Biệt danh là tên duy nhất của em trên bảng xếp hạng (học sinh không có tên thật trong hệ thống), nên
 * nhắc em không dùng tên thật hay số điện thoại. Luật kiểm tra ở api (`Gamification.normalizeNickname`); web chỉ chặn ô trống.
 */
export function NicknameForm({ current, onDone }: { current: string | null; onDone?: () => void }) {
  const t = useTranslations('student.nickname');
  const errorText = useErrorMessage();
  const { save } = useNickname();
  const [value, setValue] = useState(current ?? '');
  const id = useId();

  const submit = (event: FormEvent) => {
    event.preventDefault();
    const nickname = value.trim();
    if (!nickname) return;
    save.mutate(nickname, { onSuccess: () => onDone?.() });
  };

  return (
    <form onSubmit={submit} className="flex flex-col gap-3">
      <label htmlFor={`${id}-nickname`} className="font-display text-base font-bold text-site-ink">
        {t('label')}
      </label>
      <input
        id={`${id}-nickname`}
        value={value}
        // Không đặt maxLength: trình duyệt đếm theo đơn vị UTF-16, api đếm ký tự sau NFC (20). Chữ Việt gõ dạng tổ hợp sẽ bị
        // cắt giữa chữ dù api vẫn nhận; dài quá thì api trả NICKNAME_INVALID kèm câu giải thích.
        onChange={(event) => setValue(event.target.value)}
        autoComplete="off"
        aria-describedby={`${id}-hint`}
        className={KID_INPUT}
      />
      <p id={`${id}-hint`} className="text-sm text-site-muted">
        {t('hint')}
      </p>
      {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
      <button type="submit" disabled={save.isPending || !value.trim()} aria-busy={save.isPending} className={`${BTN_NAVY} self-start disabled:opacity-60`}>
        {current ? t('change') : t('save')}
      </button>
    </form>
  );
}
