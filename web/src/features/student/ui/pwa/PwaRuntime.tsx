'use client';

import { useTranslations } from 'next-intl';
import { useEffect } from 'react';
import { FOCUS } from '../hub/styles';
import { usePendingAttempts } from '../../offline/sync';
import { capturePwaEvents, isUpdateRequested, setWaitingWorker, useOnline, useUpdateReady } from './pwa';

/**
 * Gắn một lần ở layout học sinh: bắt sự kiện cài app, đăng ký service worker (chỉ bản production: `next dev` đổi file liên
 * tục), báo mất mạng và có bản mới (Figma V3-16). Banner nằm trên cùng, không che nút nộp bài ở đáy.
 */
export function PwaRuntime() {
  const t = useTranslations('student.pwa');
  const online = useOnline();
  const update = useUpdateReady();
  const pending = usePendingAttempts();

  useEffect(() => capturePwaEvents(), []);

  useEffect(() => {
    if (process.env.NODE_ENV !== 'production' || !('serviceWorker' in navigator)) return;
    let reloading = false;
    // Chỉ tải lại khi chính tab này bấm "Tải lại". `controllerchange` còn bắn ở lần cài đầu (`clients.claim`) và ở mọi tab
    // khác khi một tab cập nhật: tải lại lúc đó làm mất số điện thoại, OTP đang gõ hay câu trả lời chưa nộp.
    const onControllerChange = () => {
      if (reloading || !isUpdateRequested()) return;
      reloading = true;
      window.location.reload();
    };
    navigator.serviceWorker.addEventListener('controllerchange', onControllerChange);
    navigator.serviceWorker.register('/sw.js').then((registration) => {
      // Bản mới chỉ đáng báo khi trang đang được một bản cũ điều khiển (lần cài đầu thì không có gì để tải lại).
      const watch = (worker: ServiceWorker | null) => {
        if (!worker) return;
        worker.addEventListener('statechange', () => {
          if (worker.state === 'installed' && navigator.serviceWorker.controller) setWaitingWorker(worker);
        });
      };
      if (registration.waiting && navigator.serviceWorker.controller) setWaitingWorker(registration.waiting);
      watch(registration.installing);
      registration.addEventListener('updatefound', () => watch(registration.installing));
    }).catch(() => {
      // Không đăng ký được (origin không an toàn, CSP, file lỗi): app vẫn chạy như trang thường, không cache file tĩnh.
    });
    return () => navigator.serviceWorker.removeEventListener('controllerchange', onControllerChange);
  }, []);

  if (online && !update && pending === 0) return null;
  return (
    <div className="pointer-events-none fixed inset-x-0 top-0 z-50 flex flex-col items-center gap-2 px-3 pt-[max(env(safe-area-inset-top),0.75rem)]">
      {online ? null : (
        <div role="status" className="pointer-events-auto flex w-full max-w-md items-center gap-3 rounded-2xl bg-site-night px-4 py-3 text-white shadow-[var(--site-drop)]">
          <span aria-hidden="true" className="grid size-10 shrink-0 place-items-center rounded-xl bg-site-orange text-site-night">
            <OfflineIcon />
          </span>
          <span className="min-w-0">
            <span className="block font-display font-bold">{t('offlineTitle')}</span>
            <span className="block text-sm text-site-sky-text">{t('offlineText')}</span>
            {pending > 0 ? <span className="num block text-sm font-semibold text-site-orange">{t('pending', { n: pending })}</span> : null}
          </span>
        </div>
      )}
      {online && pending > 0 ? (
        <div role="status" className="pointer-events-auto flex w-full max-w-md items-center gap-3 rounded-2xl bg-site-night px-4 py-3 text-white shadow-[var(--site-drop)]">
          <span className="min-w-0">
            <span className="block font-display font-bold">{t('syncingTitle')}</span>
            <span className="num block text-sm text-site-sky-text">{t('pending', { n: pending })}</span>
          </span>
        </div>
      ) : null}
      {update ? (
        <div role="status" className="pointer-events-auto flex w-full max-w-md items-center gap-3 rounded-2xl border-2 border-site-lift bg-white px-4 py-3 shadow-[var(--site-drop)]">
          <span className="min-w-0 flex-1">
            <span className="block font-display font-bold text-site-ink">{t('updateTitle')}</span>
            <span className="block text-sm text-site-muted">{t('updateText')}</span>
          </span>
          <button type="button" onClick={update} className={`h-11 shrink-0 touch-manipulation rounded-xl bg-site-cyan px-4 font-display font-bold text-site-night ${FOCUS}`}>
            {t('reload')}
          </button>
        </div>
      ) : null}
    </div>
  );
}

function OfflineIcon() {
  return (
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d="M12 20h.01M8.5 16.43a5 5 0 0 1 7 0M5 12.86a10 10 0 0 1 5.17-2.69M19 12.86a10 10 0 0 0-2.007-1.523M2 8.82a15 15 0 0 1 4.177-2.643M22 8.82a15 15 0 0 0-11.288-3.764M2 2l20 20" />
    </svg>
  );
}
