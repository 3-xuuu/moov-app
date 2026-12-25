'use client';

import { useTranslations } from 'next-intl';
import { useCallback, useEffect, useRef, useState, useSyncExternalStore, type KeyboardEvent } from 'react';
import { createPortal } from 'react-dom';
import { BulbIcon } from '@/features/activities/story/guideIcons';
import { CloseIcon } from '@/shared/ui/icons';
import { FOCUS } from '../hub/styles';
import { useAiHints } from './ai';
import { HintPanel } from './HintPanel';

/** Trùng mốc `lg` của `LessonScreen`: từ đây khung gợi ý nằm ở cột phải, dưới đó là tờ trượt từ đáy. */
const WIDE = '(min-width: 64rem)';
function subscribeWide(notify: () => void) {
  const query = window.matchMedia(WIDE);
  query.addEventListener('change', notify);
  return () => query.removeEventListener('change', notify);
}

/** Chỗ đặt nút, chỗ đặt khung và trạng thái mở: `LessonScreen` giữ, vì cột phải chỉ có khi khung mở. */
export type HintDock = {
  buttonSlot: HTMLElement | null;
  panelSlot: HTMLElement | null;
  open: boolean;
  setOpen: (open: boolean) => void;
};

/**
 * Nút bóng đèn "Gợi ý" và khung gợi ý Moov AI (Nhóm 14, U1). Khung ẩn cho tới khi em bấm, để thẻ câu hỏi được trọn bề ngang; sai câu thì nút nhắc "Cần gợi ý?" chứ khung không tự bung ra.
 * Mở khung không trừ Kim cương, chỉ nút xin gợi ý bên trong mới trừ. Sau lần mở đầu, đóng chỉ là ẩn: lượt đang xin và đồng hồ chờ nằm trong `HintPanel`, gỡ nó ra là mất.
 */
export function HintToggle({ courseId, activityId, wrong, dock }: { courseId: string; activityId: string; wrong: boolean; dock: HintDock }) {
  const t = useTranslations('student.ai.hint');
  const { open, setOpen, buttonSlot, panelSlot } = dock;
  const wide = useSyncExternalStore(subscribeWide, () => window.matchMedia(WIDE).matches, () => false);
  const received = useAiHints(courseId, activityId, true).data?.hints?.length ?? 0;
  const [opened, setOpened] = useState(open);
  if (open && !opened) setOpened(true);
  const button = useRef<HTMLButtonElement>(null);
  const dialog = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const node = dialog.current;
    if (!node) return;
    if (open && !node.open) node.showModal();
    if (!open && node.open) node.close();
  }, [open, wide]);

  // Sai câu mà nút đã trôi khỏi màn (bài dài, điện thoại): cuộn vừa tới nút để em thấy lời nhắc. `nearest`: nút đang thấy thì không động gì.
  useEffect(() => {
    if (!wrong) return;
    const calm = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    button.current?.scrollIntoView({ block: 'nearest', behavior: calm ? 'auto' : 'smooth' });
  }, [wrong]);

  // Một `HintPanel` DUY NHẤT cho cả hai kiểu: khung vẽ vào `host`, `host` được dời sang cột phải hay tờ trượt. Vẽ thẳng vào từng chỗ thì xoay máy qua mốc `lg` là mất lượt đang xin.
  const [host] = useState(() => (typeof document === 'undefined' ? null : document.createElement('div')));
  const holdHost = useCallback(
    (node: HTMLDivElement | null) => {
      if (node && host) node.append(host);
    },
    [host],
  );

  const close = () => {
    setOpen(false);
    button.current?.focus();
  };
  // Mở xong tiêu điểm còn ở nút, nên Esc phải nghe ở cả nút lẫn khung (`<dialog>` tự lo Esc của nó).
  const closeOnEscape = (event: KeyboardEvent) => {
    if (event.key === 'Escape' && open) close();
  };
  const id = `ai-hint-${activityId}`;
  const nudge = wrong && !open;
  const panel = <div ref={holdHost} />;
  const closeButton = (
    <button type="button" aria-label={t('close')} onClick={close} className={`grid size-12 shrink-0 touch-manipulation place-items-center rounded-full bg-white text-site-text-2 hover:bg-site-paper-2 ${FOCUS}`}>
      <CloseIcon />
    </button>
  );

  return (
    <>
      {/* Sự kiện của portal đi theo cây React chứ không theo DOM: phím bấm trong khung không tới được khung cột phải bên dưới, nên phải nghe Esc ngay ở đây. */}
      {opened && host
        ? createPortal(
            <div className="contents" onKeyDown={wide ? closeOnEscape : undefined}>
              <HintPanel courseId={courseId} activityId={activityId} reveal={wrong} />
            </div>,
            host,
          )
        : null}
      {buttonSlot
        ? createPortal(
            <button
              ref={button}
              type="button"
              aria-expanded={open}
              aria-controls={id}
              onClick={() => setOpen(!open)}
              onKeyDown={closeOnEscape}
              className={`inline-flex h-12 shrink-0 scroll-mt-28 scroll-mb-[calc(var(--action-bar,140px)+1rem)] touch-manipulation items-center gap-2 rounded-2xl border-2 border-site-orange bg-site-orange-soft px-3 font-display text-base font-bold text-site-orange-ink transition-transform duration-[120ms] active:translate-y-0.5 motion-reduce:transition-none sm:px-4 ${nudge ? 'hint-nudge' : ''} ${FOCUS}`}
            >
              <BulbIcon />
              {open ? t('hide') : nudge ? t('nudge') : t('show')}
              {received > 0 ? (
                <span className="num grid h-6 min-w-6 place-items-center rounded-full bg-white px-1.5 text-sm">
                  <span aria-hidden="true">{received}</span>
                  <span className="sr-only">{t('received', { n: received })}</span>
                </span>
              ) : null}
            </button>,
            buttonSlot,
          )
        : null}
      {wide ? (
        panelSlot ? (
          createPortal(
            <div
              id={id}
              hidden={!open}
              onKeyDown={closeOnEscape}
            >
              <div className="flex justify-end">{closeButton}</div>
              {panel}
            </div>,
            panelSlot,
          )
        ) : null
      ) : (
        <dialog
          ref={dialog}
          id={id}
          aria-label={t('title')}
          // Lúc hộp thoại còn mở, nút bên dưới bị khoá tiêu điểm: phải trả tiêu điểm SAU khi đóng.
          onClose={() => {
            setOpen(false);
            button.current?.focus();
          }}
          // Bấm ra nền tối cũng đóng: chỉ khi đích là chính `<dialog>`, không phải nội dung bên trong.
          onClick={(event) => {
            if (event.target === event.currentTarget) close();
          }}
          className="m-auto mb-0 max-h-[85dvh] w-full max-w-[640px] overflow-y-auto overscroll-contain rounded-t-3xl border-2 border-site-lift bg-white p-0 text-site-text backdrop:bg-black/50"
        >
          {/* `data-lookup-scope` ở TRONG hộp thoại: tra từ gắn bảng nghĩa vào hộp thoại của vùng này; để nó tìm lên `<main>` thì bảng nằm dưới nền tối. */}
          <div data-lookup-scope className="px-4 pt-2 pb-[max(env(safe-area-inset-bottom),1rem)]">
            <div className="flex justify-end">{closeButton}</div>
            {panel}
          </div>
        </dialog>
      )}
    </>
  );
}
