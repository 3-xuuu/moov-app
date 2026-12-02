'use client';

import { useEffect, useId, useRef } from 'react';
import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { StockImagesPanel } from './ImageSourcePanels';
import type { Media } from './stockQueries';

/**
 * Hộp thoại "Thêm ảnh từ kho" của bộ chọn ảnh trong trình soạn bài (C3): chỉ còn kho ảnh Pixabay.
 * Nhập xong thì gọi `onImported` với ảnh vừa nhập (bộ chọn chọn luôn ảnh đó) và đóng.
 * `<dialog>` gốc lo khoá focus, Esc và trả focus về nút đã mở, như `ConfirmDialog`.
 */
export function ImageSourceDialog({ onImported, onClose }: { onImported: (media: Media) => void; onClose: () => void }) {
  const t = useTranslations('centerAdmin.imageSources');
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
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
      className="m-auto max-h-[90vh] w-[min(94vw,760px)] overflow-y-auto rounded-[var(--radius-card)] border border-border bg-surface p-0 text-ink shadow-xl backdrop:bg-[rgba(11,22,52,0.5)]"
    >
      <div className="flex items-start justify-between gap-4 px-5 pt-5">
        <h2 id={titleId} className="text-lg font-bold">
          {t('dialogTitle')}
        </h2>
        <Button variant="ghost" onClick={onClose}>
          {t('close')}
        </Button>
      </div>
      <div className="p-5">
        <StockImagesPanel onImported={onImported} />
      </div>
    </dialog>
  );
}
