import type { ReactNode } from 'react';

export const clockText = (seconds: number) => `${Math.floor(seconds / 60)}:${String(Math.floor(seconds % 60)).padStart(2, '0')}`;

/** Đồng hồ vòng (khung 01, 02, 05, 06): phần tô là `fraction`. Số giây là chữ thật, vòng chỉ để nhìn; không đặt aria-live (đọc mỗi giây là làm phiền). */
export function Clock({ seconds, fraction, tone, className, textClass, children }: { seconds: number; fraction: number; tone: 'prep' | 'record'; className: string; textClass: string; children?: ReactNode }) {
  const circle = 2 * Math.PI * 151;
  return (
    <div className={`relative grid shrink-0 place-items-center ${className}`}>
      <svg viewBox="0 0 320 320" aria-hidden="true" className="absolute inset-0 size-full -rotate-90">
        <circle cx="160" cy="160" r="151" fill="none" strokeWidth="18" className="stroke-site-lift" />
        <circle
          cx="160"
          cy="160"
          r="151"
          fill="none"
          strokeWidth="18"
          strokeLinecap="round"
          strokeDasharray={circle}
          strokeDashoffset={circle * (1 - Math.min(1, Math.max(0, fraction)))}
          className={tone === 'record' ? 'stroke-site-red-ink' : 'stroke-site-navy'}
        />
      </svg>
      <div className="text-center">
        <p role="timer" className={`num font-display leading-none font-bold text-site-ink ${textClass}`}>
          {clockText(seconds)}
        </p>
        {children}
      </div>
    </div>
  );
}
