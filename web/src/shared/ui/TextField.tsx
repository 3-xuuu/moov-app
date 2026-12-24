import { useId, type ComponentProps, type ReactNode } from 'react';

// ComponentProps (không phải InputHTMLAttributes): có cả `ref`, để màn hình đưa focus về đúng ô (React 19).
type Props = Omit<ComponentProps<'input'>, 'id'> & {
  label: string;
  /** Giới hạn của trường (độ dài mật khẩu, định dạng): luôn hiện, gắn với ô nhập bằng aria-describedby. */
  hint?: ReactNode;
  error?: string;
};

/** Nhãn ở trên ô nhập, gợi ý và lỗi ở dưới. Chữ trong ô 16px để iOS không tự phóng to khi chạm vào. */
export function TextField({ label, hint, error, className = '', ...input }: Props) {
  const id = useId();
  const hintId = hint ? `${id}-hint` : undefined;
  const errorId = error ? `${id}-error` : undefined;
  const describedBy = [hintId, errorId].filter(Boolean).join(' ') || undefined;

  return (
    <div className={className}>
      <label htmlFor={id} className="mb-2 block text-sm font-medium">
        {label}
      </label>
      <input
        id={id}
        aria-invalid={error ? true : undefined}
        aria-describedby={describedBy}
        className="block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track aria-invalid:border-negative"
        {...input}
      />
      {hint ? (
        <p id={hintId} className="mt-1.5 text-xs text-muted">
          {hint}
        </p>
      ) : null}
      {error ? (
        <p id={errorId} className="mt-1.5 text-xs text-negative">
          {error}
        </p>
      ) : null}
    </div>
  );
}
