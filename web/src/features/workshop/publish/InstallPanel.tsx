'use client';

import { useTranslations } from 'next-intl';
import { useDevice } from '@/features/student/ui/pwa/pwa';

/** Sự kiện `beforeinstallprompt` của Chrome và Edge trên Android và máy tính: gọi `prompt()` mở hộp cài của trình duyệt. */
export type InstallPrompt = Event & { prompt: () => Promise<void>; userChoice: Promise<{ outcome: string }> };

/**
 * Hướng dẫn cài app ra màn hình chính ở trang app của em. Android (Chrome): một nút "Cài app" bấm là mở hộp cài luôn. Trình duyệt không gửi sự kiện cài
 * (Firefox, trình duyệt trong Zalo hay Facebook): chỉ cách qua menu. iPhone, iPad: không có hộp cài nên là ba bước có hình. Máy tính không có gì để hiện,
 * trừ khi trình duyệt đã gửi sự kiện cài. Màu viết thẳng (nền ink, chữ trắng) vì trang này nằm ngoài `.kid-scope`: `--on-primary` ở đây không có giá trị nên
 * nút `bg-primary text-on-primary` ra chữ tối trên nền tối.
 */
export function InstallPanel({ prompt, onInstall, selfApp }: { prompt: InstallPrompt | null; onInstall: () => void; selfApp: boolean }) {
  const t = useTranslations('student.learn.appBuilder.published');
  const device = useDevice();
  if (!device || device.standalone) return null;
  if (!prompt && !device.touch) return null;

  return (
    <section aria-labelledby="app-install-title" className="rounded-2xl border border-control bg-surface p-4 text-sm">
      <h2 id="app-install-title" className="font-display text-base font-bold">
        {t('installTitle')}
      </h2>
      <p className="mt-0.5 text-muted">{t('installLead')}</p>
      {device.ios ? (
        <>
          <ol className="mt-3 flex flex-col gap-2">
            <Step n={1} icon={<ShareIcon />} text={t('installIosShare')} />
            <Step n={2} icon={<AddIcon />} text={t('installIosAdd')} />
            <Step n={3} icon={<CheckIcon />} text={t('installIosConfirm')} />
          </ol>
          <p className="mt-3 text-muted">{t('installIosSafari')}</p>
          {selfApp ? <p className="mt-1 text-muted">{t('installIosLogin')}</p> : null}
        </>
      ) : prompt ? (
        <button type="button" onClick={onInstall} className="mt-3 inline-flex min-h-12 w-full items-center justify-center gap-2 rounded-xl bg-ink px-4 text-base font-bold text-white active:opacity-80">
          <DownloadIcon />
          {t('installButton')}
        </button>
      ) : (
        <p className="mt-3 rounded-xl bg-raised p-3">{t('installAndroidManual')}</p>
      )}
    </section>
  );

  function Step({ n, icon, text }: { n: number; icon: React.ReactNode; text: string }) {
    return (
      <li className="flex items-center gap-3 rounded-xl bg-raised p-3">
        <span aria-hidden="true" className="grid size-8 shrink-0 place-items-center rounded-full bg-ink font-display text-sm font-bold text-white">
          {n}
        </span>
        <span className="sr-only">{t('installStep', { n })}: </span>
        <span className="min-w-0 flex-1 text-[15px] leading-snug">{text}</span>
        <span className="shrink-0 text-ink">{icon}</span>
      </li>
    );
  }
}

const svg = { width: 24, height: 24, viewBox: '0 0 24 24', fill: 'none', stroke: 'currentColor', strokeWidth: 2, strokeLinecap: 'round', strokeLinejoin: 'round', 'aria-hidden': true } as const;

function ShareIcon() {
  return (
    <svg {...svg}>
      <path d="M12 2v13M16 6l-4-4-4 4M4 12v8a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-8" />
    </svg>
  );
}
function AddIcon() {
  return (
    <svg {...svg}>
      <rect x="3" y="3" width="18" height="18" rx="4" />
      <path d="M12 8v8M8 12h8" />
    </svg>
  );
}
function CheckIcon() {
  return (
    <svg {...svg}>
      <circle cx="12" cy="12" r="9" />
      <path d="m8 12.5 2.8 2.8L16 9.5" />
    </svg>
  );
}
function DownloadIcon() {
  return (
    <svg {...svg}>
      <path d="M12 3v12M7 11l5 5 5-5M5 21h14" />
    </svg>
  );
}
