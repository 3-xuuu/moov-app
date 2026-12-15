'use client';

import { useTranslations } from 'next-intl';
import { SpeakButton } from '../readAloud/SpeakButton';
import { HandIcon } from './icons';
import type { StepBlock } from './scenes';

/**
 * Một bước "Thử tay" (STEP): số bước to và chữ hướng dẫn trên nền trắng, nút loa nếu có đọc to. Mỗi bước một màn (`StoryScene` lo ảnh, nút "Tớ làm xong rồi" và chấm tiến độ); dãy bước là các
 * màn liền nhau do `StoryPlayer` xếp, nên chấm tiến độ chung chạy suốt bài.
 */
export function GuidedStep({ id, step, n, of }: { id: string; step: StepBlock; n: number; of: number }) {
  const t = useTranslations('student.story');
  return (
    <div className="flex items-start gap-4 rounded-3xl border-2 border-[var(--map-main,var(--site-cyan-ink))] bg-white p-4 shadow-[0_4px_0_var(--map-edge,var(--site-lift))] sm:gap-5 sm:p-5">
      <span className="grid size-14 shrink-0 place-items-center rounded-2xl bg-[var(--map-main,var(--site-cyan-ink))] text-white" aria-hidden="true">
        <HandIcon size={28} />
      </span>
      <div className="min-w-0 flex-1">
        <p className="num font-display text-base font-bold text-site-text-2">{t('step', { n, total: of })}</p>
        <p className="mt-1 font-display text-[22px] leading-[1.5] font-medium whitespace-pre-line text-site-ink sm:text-2xl sm:leading-[1.5]">{step.text}</p>
        {step.speak ? (
          <div className="mt-3">
            <SpeakButton large item={{ id, markdown: step.text, lang: step.lang, audioUrl: step.audioUrl }} />
          </div>
        ) : null}
      </div>
    </div>
  );
}
