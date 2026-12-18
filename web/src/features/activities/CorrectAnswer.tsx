import type { ReactNode } from 'react';
import { useTranslations } from 'next-intl';

/**
 * Khung "Đáp án đúng" hiện sau khi em làm sai (điền chỗ trống, đáp số, nối cặp, thứ tự, hội thoại): thẻ xanh, dấu tích tròn, nhãn nhỏ rồi đáp án
 * to và đậm. Nghĩa nằm ở chữ và dấu tích, không chỉ ở màu. `data-correct-answer` để e2e tìm.
 */
export function CorrectAnswer({ label, compact = false, children }: { label?: string; compact?: boolean; children: ReactNode }) {
  const t = useTranslations('student.learn.correctAnswer');
  return (
    <div
      data-correct-answer=""
      className={`flex items-start gap-3 rounded-2xl border-2 border-positive bg-pill-positive-bg shadow-[0_3px_0_var(--positive)] motion-safe:animate-[kid-rise_220ms_ease-out] ${compact ? 'px-3 py-2' : 'px-4 py-3'}`}
    >
      <span aria-hidden="true" className="mt-0.5 flex size-7 shrink-0 items-center justify-center rounded-full bg-positive text-white">
        <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round">
          <path d="m3.5 8.5 3 3 6-7" />
        </svg>
      </span>
      <div className="min-w-0">
        <p className="text-xs font-bold tracking-wide text-pill-positive-ink uppercase">{label ?? t('title')}</p>
        <div className={`font-display font-bold break-words text-pill-positive-ink ${compact ? 'text-base' : 'text-lg'}`}>{children}</div>
      </div>
    </div>
  );
}
