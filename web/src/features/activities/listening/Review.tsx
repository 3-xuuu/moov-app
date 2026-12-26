'use client';

import { useTranslations } from 'next-intl';
import type { ScriptLine } from '../types';
import { AudioClip } from './AudioClip';
import { Script } from './Script';

/**
 * Bài nghe ở kết quả đề thi (chỉ khi đề cho xem đáp án): nghe lại, tua thoải mái và xem lời băng. `audioUrl` null khi file đã bị xoá khỏi thư viện, lúc đó còn lời băng.
 */
export function ListeningReview({ audioUrl, script }: { audioUrl: string | null; script: ScriptLine[] | null }) {
  const t = useTranslations('student.learn.listening');
  if (!audioUrl && !script?.length) return null;
  return (
    <details className="mt-2">
      <summary className="flex min-h-11 cursor-pointer items-center font-display text-[15px] font-bold text-site-navy underline underline-offset-2">{t(script?.length ? 'review' : 'replay')}</summary>
      <div className="mt-2 flex flex-col gap-3">
        {audioUrl ? <AudioClip key={audioUrl} src={audioUrl} playLabel={t('replay')} pauseLabel={t('pause')} seekLabel={t('seek')} errorLabel={t('loadFailed')} /> : null}
        {script?.length ? <Script title={t('script')} lines={script} /> : null}
      </div>
    </details>
  );
}
