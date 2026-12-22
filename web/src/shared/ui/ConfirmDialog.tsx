'use client';

import { useEffect, useId, useRef, type ReactNode } from 'react';
import { Button } from './Button';

/**
 * Hộp thoại xác nhận cho thao tác không hoàn tác được (Figma V5-07 "Huỷ mã này?"). Dùng `<dialog>` gốc: trình duyệt lo khoá focus trong
 * hộp, nền mờ, Esc để đóng và trả focus về nút đã mở; không cần thư viện. Nút an toàn (giữ lại) nhận focus đầu tiên.
 *
 * @param icon         ô biểu tượng cạnh tiêu đề (ví dụ cảnh báo); @param subtitle dòng nổi bật dưới tiêu đề (ví dụ mã đang huỷ)
 * @param hint         chú thích nhỏ ở cuối thân hộp
 * @param confirmLabel chữ nút xác nhận (nói rõ hậu quả, ví dụ "Huỷ mã · hoàn 1 credit")
 * @param error        lỗi của lần xác nhận trước, hiện trong hộp
 */
export function ConfirmDialog({
  title,
  icon,
  subtitle,
  hint,
  confirmIcon,
  children,
  confirmLabel,
  confirmVariant = 'solidDanger',
  cancelLabel,
  pending,
  confirmDisabled = false,
  error,
  onConfirm,
  onCancel,
}: {
  title: string;
  icon?: ReactNode;
  subtitle?: ReactNode;
  hint?: ReactNode;
  confirmIcon?: ReactNode;
  children: ReactNode;
  confirmLabel: string;
  /** Mặc định đỏ (thao tác phá huỷ); `credit` cho xác nhận trả credit. */
  confirmVariant?: 'solidDanger' | 'credit' | 'primary';
  cancelLabel: string;
  pending: boolean;
  /** Chưa cho xác nhận (ví dụ chưa chọn lý do); nút vẫn hiện. */
  confirmDisabled?: boolean;
  error?: string | null;
  onConfirm: () => void;
  onCancel: () => void;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  useEffect(() => {
    const dialog = ref.current;
    if (dialog && !dialog.open) dialog.showModal();
    return () => dialog?.close();
  }, []);

  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      // Esc và bấm ra ngoài đều là "giữ lại".
      onCancel={(event) => {
        event.preventDefault();
        if (!pending) onCancel();
      }}
      onClick={(event) => {
        if (event.target === ref.current && !pending) onCancel();
      }}
      className="m-auto w-[min(92vw,480px)] rounded-[var(--radius-card)] border border-border bg-surface p-0 text-ink shadow-xl backdrop:bg-[rgba(11,22,52,0.5)]"
    >
      <div className="flex gap-4 px-6 pt-6">
        {icon ? (
          <span aria-hidden="true" className="grid size-11 flex-none place-items-center rounded-[10px] bg-pill-negative-bg text-negative">
            {icon}
          </span>
        ) : null}
        <div className="min-w-0">
          <h2 id={titleId} className="text-xl leading-7 font-bold">
            {title}
          </h2>
          {subtitle ? <p className="num mt-0.5 font-mono text-lg font-bold tracking-wide">{subtitle}</p> : null}
        </div>
      </div>
      <div className="flex flex-col gap-3 px-6 pt-4 pb-5 text-[15px] text-ink">
        {children}
        {hint ? <p className="text-[13px] text-muted">{hint}</p> : null}
        {error ? (
          <p role="alert" className="text-sm text-negative">
            {error}
          </p>
        ) : null}
      </div>
      <div className="flex flex-wrap justify-end gap-2 border-t border-rule px-6 py-4">
        <Button autoFocus onClick={onCancel} disabled={pending}>
          {cancelLabel}
        </Button>
        <Button variant={confirmVariant} pending={pending} disabled={confirmDisabled} onClick={onConfirm}>
          {confirmIcon}
          {confirmLabel}
        </Button>
      </div>
    </dialog>
  );
}
