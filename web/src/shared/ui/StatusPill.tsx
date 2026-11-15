import type { ReactNode } from 'react';

type Tone = 'positive' | 'warning' | 'negative' | 'neutral' | 'accent';

const TONES: Record<Tone, string> = {
  positive: 'bg-pill-positive-bg text-pill-positive-ink',
  warning: 'bg-pill-warning-bg text-pill-warning-ink',
  negative: 'bg-pill-negative-bg text-pill-negative-ink',
  neutral: 'bg-pill-neutral-bg text-pill-neutral-ink',
  accent: 'bg-accent-soft text-accent-ink',
};

/** Nhãn trạng thái trong một dòng: nền nhạt, chữ đậm cùng hue. Không bao giờ bị ép co lại hay xuống dòng. */
export function StatusPill({ tone, children }: { tone: Tone; children: ReactNode }) {
  return (
    <span className={`inline-flex h-5 flex-none items-center rounded-full px-2 text-xs font-medium whitespace-nowrap ${TONES[tone]}`}>
      {children}
    </span>
  );
}
