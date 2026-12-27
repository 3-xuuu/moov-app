'use client';

import { useEffect, useId, useRef, type ReactNode } from 'react';
import { AlertCircleIcon, TypeIcon } from './icons';

/**
 * Hộp hỏi lại trước khi nộp bài còn trống hay thiếu chữ (mockup 80, khung 07 và 08), cũng là hộp "sang phần kế" của phòng viết. `<dialog>` gốc lo khoá focus và Esc (= viết tiếp). Nút giữ lại là nút
 * chính và nhận focus; điện thoại hộp bám đáy, nút chính đứng trên.
 */
export function ShortfallDialog({ title, children, keepLabel, keepIcon = <TypeIcon />, confirmLabel, onKeep, onConfirm }: { title: string; children: ReactNode; keepLabel: string; keepIcon?: ReactNode; confirmLabel: string; onKeep: () => void; onConfirm: () => void }) {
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
      role="alertdialog"
      aria-labelledby={titleId}
      onCancel={(event) => {
        event.preventDefault();
        onKeep();
      }}
      className="m-auto mb-0 max-h-[90dvh] w-full max-w-full overflow-y-auto rounded-t-3xl bg-white p-5 text-center text-site-text backdrop:bg-[rgba(11,31,68,0.55)] sm:mb-auto sm:w-[min(92vw,520px)] sm:rounded-3xl sm:p-7"
    >
      <span aria-hidden="true" className="mx-auto mb-3 grid size-14 place-items-center rounded-2xl bg-site-reward-soft text-site-orange-ink">
        <AlertCircleIcon />
      </span>
      <h2 id={titleId} className="font-display text-xl font-bold text-site-ink">
        {title}
      </h2>
      <div className="mt-2 flex flex-col gap-2 text-base">{children}</div>
      <div className="mt-5 flex flex-col gap-3 sm:flex-row-reverse sm:justify-center">
        <button
          type="button"
          autoFocus
          onClick={onKeep}
          className="flex h-13 touch-manipulation items-center justify-center gap-2 rounded-2xl bg-site-orange px-6 font-display text-lg font-bold text-site-night shadow-[0_4px_0_var(--site-orange-edge)] focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy"
        >
          {keepIcon}
          {keepLabel}
        </button>
        <button type="button" onClick={onConfirm} className="h-13 touch-manipulation rounded-2xl border-2 border-site-lift bg-white px-6 font-display font-bold text-site-ink focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy">
          {confirmLabel}
        </button>
      </div>
    </dialog>
  );
}
