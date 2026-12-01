'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useId, useRef, useState } from 'react';
import { useAdminSession } from '@/features/center-admin/ui/AdminContext';
import { Button } from '@/shared/ui/Button';
import { SharedImagesPanel, StockImagesPanel } from './ImageSourcePanels';
import type { Media } from './stockQueries';

type Tab = 'shared' | 'stock';

/**
 * Hộp thoại "Thêm ảnh từ kho" của bộ chọn ảnh trong trình soạn bài (C3): hai tab, "Kho ảnh Moov" và "Pixabay" (ẩn khi api tắt). Nhập xong thì gọi `onImported` với ảnh vừa nhập
 * (bộ chọn chọn luôn ảnh đó) và đóng. `<dialog>` gốc lo khoá focus, Esc và trả focus về nút đã mở, như `ConfirmDialog`.
 */
export function ImageSourceDialog({ stockAvailable, onImported, onClose }: { stockAvailable: boolean; onImported: (media: Media) => void; onClose: () => void }) {
  const t = useTranslations('centerAdmin.imageSources');
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  // Trung tâm MOOV không nhập từ kho chung của chính mình: chỉ có Pixabay (nút mở hộp thoại chỉ hiện khi Pixabay bật).
  const session = useAdminSession();
  const [tab, setTab] = useState<Tab>(session.isMoov ? 'stock' : 'shared');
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
      <div className="px-5 pt-3">
        <ImageSourceTabs tab={tab} onTab={setTab} stockAvailable={stockAvailable} sharedAvailable={!session.isMoov} />
      </div>
      <div className="p-5">{tab === 'shared' ? <SharedImagesPanel onImported={onImported} /> : <StockImagesPanel onImported={onImported} />}</div>
    </dialog>
  );
}

/** Hai tab nguồn ảnh (kho chung Moov, Pixabay); Pixabay ẩn khi api tắt (không có khoá). Dùng ở hộp thoại và ở Thư viện media (có thêm tab "Của trung tâm"). */
export function ImageSourceTabs({ tab, onTab, stockAvailable, sharedAvailable = true }: { tab: Tab; onTab: (tab: Tab) => void; stockAvailable: boolean; sharedAvailable?: boolean }) {
  const t = useTranslations('centerAdmin.imageSources');
  const tabs: Tab[] = [...(sharedAvailable ? (['shared'] as const) : []), ...(stockAvailable ? (['stock'] as const) : [])];
  return (
    <div role="group" aria-label={t('tabs')} className="inline-flex rounded-[var(--radius-control)] bg-raised p-1">
      {tabs.map((value) => (
        <button
          key={value}
          type="button"
          aria-pressed={tab === value}
          onClick={() => onTab(value)}
          className={`h-9 rounded-[6px] px-3.5 text-sm font-medium transition-colors focus-visible:outline-2 focus-visible:outline-accent ${tab === value ? 'bg-surface text-ink shadow-sm' : 'text-muted hover:text-ink'}`}
        >
          {t(`tab.${value}`)}
        </button>
      ))}
    </div>
  );
}
