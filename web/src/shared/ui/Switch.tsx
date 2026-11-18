'use client';

import { useId } from 'react';

/**
 * Công tắc bật tắt một lựa chọn (Figma V5-09): chữ bên trái, công tắc bên phải. Là `<button role="switch">` nên bàn phím (Space,
 * Enter) và trình đọc màn hình dùng được; nhãn gắn bằng `aria-labelledby`. Đổi tức thì, không có bước "áp dụng". `hint` nói lý do khi
 * công tắc bị khoá (`disabled`).
 */
export function Switch({ label, checked, onChange, disabled = false, hint }: { label: string; checked: boolean; onChange: (checked: boolean) => void; disabled?: boolean; hint?: string }) {
  const id = useId();
  const hintId = `${id}-hint`;
  return (
    <div className="flex min-h-11 items-center justify-between gap-4 py-1">
      <span className="min-w-0">
        <span id={id} className="block text-[15px] font-medium">
          {label}
        </span>
        {hint ? (
          <span id={hintId} className="block text-[13px] text-muted">
            {hint}
          </span>
        ) : null}
      </span>
      <button
        type="button"
        role="switch"
        aria-checked={checked}
        aria-labelledby={id}
        aria-describedby={hint ? hintId : undefined}
        disabled={disabled}
        onClick={() => onChange(!checked)}
        className={`relative h-6 w-11 flex-none rounded-full transition-colors disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${checked ? 'bg-primary' : 'bg-control'}`}
      >
        <span aria-hidden="true" className={`absolute top-0.5 left-0.5 size-5 rounded-full bg-surface shadow-sm transition-transform ${checked ? 'translate-x-5' : ''}`} />
      </button>
    </div>
  );
}
