'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useRef } from 'react';
import { AskParents } from './AskParents';

/** Hộp "Xin bố mẹ" mở từ nút "+" cạnh số Kim cương ở thanh trên (Figma V2-09). Dùng `<dialog>` gốc: khoá focus, Esc để đóng, trả focus về nút "+". */
export function AskParentsDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const t = useTranslations('student.ai');
  const dialog = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const element = dialog.current;
    if (!element) return;
    if (open && !element.open) element.showModal();
    if (!open && element.open) element.close();
  }, [open]);

  return (
    <dialog ref={dialog} onClose={onClose} aria-labelledby="ask-parents-title" className="m-auto w-[min(92vw,440px)] rounded-[calc(24px*var(--tenant-radius-scale,1))] border-[3px] border-site-lift bg-white p-5 text-site-text backdrop:bg-black/50">
      <h2 id="ask-parents-title" className="font-display text-xl font-bold text-site-ink">
        {t('plus')}
      </h2>
      <p className="mt-1 text-[15px] text-site-text-2">{t('noCredit.text')}</p>
      {open ? <AskParents onNavigate={onClose} /> : null}
      <button type="button" onClick={onClose} className="mt-4 min-h-11 w-full rounded-xl font-display text-[15px] font-bold text-site-text-2 hover:bg-site-paper-2 focus-visible:outline-2 focus-visible:outline-site-navy">
        {t('close')}
      </button>
    </dialog>
  );
}
