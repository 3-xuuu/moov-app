'use client';

import { useEffect, useId, useRef, type ReactNode } from 'react';
import { Button } from './Button';

/**
 * Hộp thoại xác nhận cho thao tác không hoàn tác được (Figma V5-07 "Huỷ mã này?"). Dùng `<dialog>` gốc: trình duyệt lo khoá focus trong
 * hộp, nền mờ, Esc để đóng và trả focus về nút đã mở; không cần thư viện. Nút an toàn (giữ lại) nhận focus đầu tiên.
 *
 * @param confirmLabel chữ nút xác nhận (nói rõ hậu quả, ví dụ "Huỷ mã · hoàn 1 credit")
 * @param error        lỗi của lần xác nhận trước, hiện trong hộp
 */
export function ConfirmDialog({
  title,
  children,
  confirmLabel,
  cancelLabel,
  pending,
  error,
  onConfirm,
  onCancel,
}: {
  title: string;
  children: ReactNode;
  confirmLabel: string;
  cancelLabel: string;
  pending: boolean;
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
      className="m-auto w-[min(92vw,460px)] rounded-[var(--radius-card)] border border-border bg-surface p-0 text-ink shadow-xl backdrop:bg-[rgba(11,22,52,0.5)]"
    >
      <div className="p-6">
        <h2 id={titleId} className="text-lg font-semibold">
          {title}
        </h2>
        <div className="mt-2 flex flex-col gap-2 text-sm text-muted">{children}</div>
        {error ? (
          <p role="alert" className="mt-3 text-sm text-negative">
            {error}
          </p>
        ) : null}
        <div className="mt-5 flex flex-wrap justify-end gap-2">
          <Button autoFocus onClick={onCancel} disabled={pending}>
            {cancelLabel}
          </Button>
          <Button variant="danger" pending={pending} onClick={onConfirm}>
            {confirmLabel}
          </Button>
        </div>
      </div>
    </dialog>
  );
}
