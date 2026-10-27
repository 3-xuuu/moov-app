import type { ReactNode } from 'react';

type Tone = 'info' | 'success' | 'error';

const TONES: Record<Tone, string> = {
  info: 'bg-accent-soft text-accent-ink',
  success: 'bg-pill-positive-bg text-pill-positive-ink',
  error: 'bg-pill-negative-bg text-pill-negative-ink',
};

/** Thông báo trong khối: lỗi đọc ngay (role=alert), thông tin và kết quả đọc lịch sự (role=status). */
export function Notice({ tone = 'info', children }: { tone?: Tone; children: ReactNode }) {
  return (
    <div role={tone === 'error' ? 'alert' : 'status'} className={`rounded-[var(--radius-card)] px-4 py-3 text-sm ${TONES[tone]}`}>
      {children}
    </div>
  );
}
