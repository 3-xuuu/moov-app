'use client';

import { useEffect, useId, useRef, type FormEvent, type ReactNode } from 'react';
import { Button } from './Button';

/**
 * Hộp thoại có biểu mẫu (Figma V5-12 "Mời giáo viên"). Cùng cách dựng với `ConfirmDialog`: `<dialog>` gốc lo khoá focus, nền mờ, Esc
 * và trả focus về nút đã mở; Esc và bấm ra ngoài là huỷ (trừ lúc đang gửi). Ô nhập đầu tiên nhận focus nhờ `autoFocus` của
 * chính ô đó. Lỗi của lần gửi hiện trong hộp, không đóng hộp.
 *
 * @param icon        ô biểu tượng cạnh tiêu đề
 * @param description câu giải thích dưới tiêu đề
 * @param hint        chú thích nhỏ ở cuối thân hộp
 * @param onSubmit    nhận `FormData` của biểu mẫu; hộp chỉ đóng khi người gọi bỏ nó khỏi cây
 */
export function FormDialog({
  title,
  icon,
  description,
  hint,
  submitIcon,
  submitLabel,
  cancelLabel,
  pending,
  submitDisabled = false,
  wide = false,
  error,
  onSubmit,
  onCancel,
  children,
}: {
  title: string;
  icon?: ReactNode;
  description?: ReactNode;
  hint?: ReactNode;
  submitIcon?: ReactNode;
  submitLabel: string;
  cancelLabel: string;
  pending: boolean;
  /** Chưa cho gửi (ví dụ chưa chọn gì); nút vẫn hiện. */
  submitDisabled?: boolean;
  /** Hộp rộng cho biểu mẫu hai cột (chọn mẫu đề); thân hộp tự cuộn khi cao hơn màn hình. */
  wide?: boolean;
  error?: string | null;
  onSubmit: (data: FormData) => void;
  onCancel: () => void;
  children: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  // Bấm ra ngoài chỉ tính khi cả lúc nhấn lẫn lúc nhả đều ở nền: kéo chọn chữ trong ô nhập rồi nhả chuột ngoài hộp
  // cũng sinh `click` ở chính <dialog> và sẽ làm mất những gì đã gõ.
  const pressedOnBackdrop = useRef(false);
  useEffect(() => {
    const dialog = ref.current;
    if (dialog && !dialog.open) dialog.showModal();
    return () => dialog?.close();
  }, []);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!pending) onSubmit(new FormData(event.currentTarget));
  }

  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      onCancel={(event) => {
        event.preventDefault();
        if (!pending) onCancel();
      }}
      onMouseDown={(event) => {
        pressedOnBackdrop.current = event.target === ref.current;
      }}
      onClick={(event) => {
        if (event.target === ref.current && pressedOnBackdrop.current && !pending) onCancel();
        pressedOnBackdrop.current = false;
      }}
      className={`m-auto ${wide ? 'w-[min(94vw,820px)]' : 'w-[min(92vw,500px)]'} rounded-[var(--radius-card)] border border-border bg-surface p-0 text-ink shadow-xl backdrop:bg-[rgba(11,22,52,0.5)]`}
    >
      <form onSubmit={submit}>
        <div className="flex gap-4 px-6 pt-6">
          {icon ? (
            <span aria-hidden="true" className="grid size-11 flex-none place-items-center rounded-[10px] bg-accent-soft text-accent-ink">
              {icon}
            </span>
          ) : null}
          <div className="min-w-0">
            <h2 id={titleId} className="text-xl leading-7 font-bold">
              {title}
            </h2>
            {description ? <p className="mt-1 text-sm text-muted">{description}</p> : null}
          </div>
        </div>
        <div className="flex flex-col gap-4 px-6 pt-5 pb-5">
          {children}
          {hint ? <p className="text-[13px] text-muted">{hint}</p> : null}
          {error ? (
            <p role="alert" className="text-sm text-negative">
              {error}
            </p>
          ) : null}
        </div>
        <div className="flex flex-wrap justify-end gap-2 border-t border-rule px-6 py-4">
          <Button onClick={onCancel} disabled={pending}>
            {cancelLabel}
          </Button>
          <Button type="submit" variant="primary" pending={pending} disabled={submitDisabled}>
            {submitIcon}
            {submitLabel}
          </Button>
        </div>
      </form>
    </dialog>
  );
}
