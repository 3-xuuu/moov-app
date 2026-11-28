'use client';

import { useState, useSyncExternalStore } from 'react';
import { useTranslations } from 'next-intl';
import { CenterAvatar } from '@/shared/ui/CenterAvatar';
import { BTN_NAVY } from '../hub/styles';
import { useDevice, useInstallPrompt } from '../pwa/pwa';

const dismissKey = (slug: string) => `moov.install.dismissed.${slug}`;
const readDismissed = (slug: string) => {
  try {
    return window.localStorage.getItem(dismissKey(slug)) === '1';
  } catch {
    return false; // trình duyệt chặn lưu trữ: coi như chưa ẩn
  }
};
const noopSubscribe = () => () => {};

/**
 * Gợi ý cài app ra màn hình chính (AGENTS.md, mục PWA; Figma V3-06). Hiện ở ba nơi: sau khi kích hoạt mã, ở trang chủ
 * (`dismissSlug`: em bấm "Để sau" thì ẩn trên máy này) và ở menu "Em" (luôn hiện, để cài được bất cứ lúc nào).
 * Android, Chrome: nút mở hộp cài của trình duyệt (`beforeinstallprompt`). Android khi trình duyệt không gửi sự kiện đó
 * (Firefox, Samsung Internet, hay Chrome chưa đủ điều kiện): hướng dẫn qua menu của trình duyệt. iPhone, iPad: không có hộp
 * cài, nên hiện hai bước "Chia sẻ" rồi "Thêm vào MH chính", và nói trước app đã cài có cookie riêng nên phải đăng nhập lại
 * một lần (plan mục 2, điểm 11, 12). App đã cài, hoặc máy tính (không có "Thêm vào màn hình chính"): không hiện gì.
 */
export function InstallGuide({ center, dismissSlug }: { center: { name: string; logoUrl: string | null }; dismissSlug?: string }) {
  const t = useTranslations('student.install');
  const device = useDevice();
  const install = useInstallPrompt();
  const dismissedBefore = useSyncExternalStore(noopSubscribe, () => (dismissSlug ? readDismissed(dismissSlug) : false), () => true);
  const [dismissedNow, setDismissedNow] = useState(false);
  if (!device || device.standalone || !device.touch) return null;
  if (dismissSlug && (dismissedBefore || dismissedNow)) return null;

  const dismiss = () => {
    if (!dismissSlug) return;
    setDismissedNow(true);
    try {
      window.localStorage.setItem(dismissKey(dismissSlug), '1');
    } catch {
      // không lưu được thì chỉ ẩn trong lần mở này
    }
  };

  return (
    <section aria-labelledby="install-title" className="rounded-2xl border-2 border-site-lift bg-site-paper-2 p-4">
      <div className="flex items-center gap-3">
        <CenterAvatar name={center.name} logoUrl={center.logoUrl} size={44} />
        <div>
          <h2 id="install-title" className="font-display text-lg leading-tight font-bold text-site-ink">
            {t('title')}
          </h2>
          <p className="text-sm text-site-muted">{t('lead')}</p>
        </div>
      </div>
      {device.ios ? (
        <>
          <ol className="mt-3 grid grid-cols-2 gap-2">
            <li className="rounded-xl bg-white p-3">
              <p className="font-display text-[13px] font-bold text-site-cyan-ink">{t('step', { n: 1 })}</p>
              <p className="mt-1 flex items-center gap-2 text-[15px] text-site-ink">
                <ShareIcon />
                {t('iosShare')}
              </p>
            </li>
            <li className="rounded-xl bg-white p-3">
              <p className="font-display text-[13px] font-bold text-site-cyan-ink">{t('step', { n: 2 })}</p>
              <p className="mt-1 text-[15px] text-site-ink">{t('iosAdd')}</p>
            </li>
          </ol>
          <p className="mt-3 text-sm text-site-muted">{t('iosNote')}</p>
        </>
      ) : install ? (
        <button type="button" onClick={() => void install()} className={`${BTN_NAVY} mt-3 w-full`}>
          {t('android')}
        </button>
      ) : (
        <p className="mt-3 rounded-xl bg-white p-3 text-[15px] text-site-ink">{t('androidManual')}</p>
      )}
      {dismissSlug ? (
        <button type="button" onClick={dismiss} className="mt-2 flex h-11 w-full touch-manipulation items-center justify-center rounded-xl font-display text-[15px] font-semibold text-site-muted">
          {t('later')}
        </button>
      ) : null}
    </section>
  );
}

function ShareIcon() {
  return (
    <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" className="shrink-0 text-site-navy">
      <path d="M12 2v13M16 6l-4-4-4 4M4 12v8a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-8" />
    </svg>
  );
}
