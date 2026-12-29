'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useSearchParams } from 'next/navigation';
import { ExamWritingsScreen } from './ExamWritingsScreen';
import { SpeakingReview } from './SpeakingReview';

const TAB = 'flex min-h-11 items-center rounded-[6px] px-4 text-sm font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-accent';

/** Chấm bài của đề thi: bài viết, hay bài nói máy đã chấm. Loại đang xem nằm trên URL ({@code ?kind=speaking}). */
export function ExamGradingScreen() {
  const t = useTranslations('centerAdmin.speakingReview');
  const params = useSearchParams();
  const speaking = params.get('kind') === 'speaking';
  // Đang chấm một bài viết thì màn chấm chiếm cả trang.
  const grading = params.has('attempt');
  return (
    <>
      {grading ? null : (
        <nav aria-label={t('kinds')} className="mb-4 inline-flex gap-1 rounded-[var(--radius-control)] border border-control bg-surface p-0.5">
          {[false, true].map((isSpeaking) => (
            <Link
              key={String(isSpeaking)}
              href={isSpeaking ? '/admin/exam-writings?kind=speaking' : '/admin/exam-writings'}
              aria-current={speaking === isSpeaking ? 'page' : undefined}
              className={`${TAB} ${speaking === isSpeaking ? 'bg-primary text-white' : 'text-ink hover:bg-raised'}`}
            >
              {t(isSpeaking ? 'kindSpeaking' : 'kindWriting')}
            </Link>
          ))}
        </nav>
      )}
      {speaking ? <SpeakingReview /> : <ExamWritingsScreen />}
    </>
  );
}
