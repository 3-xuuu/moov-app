'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useRef, useState } from 'react';
import { FOCUS } from '@/features/student/ui/hub/styles';
import { SpeakButton } from '../readAloud/SpeakButton';
import type { Guide } from '../types';
import { GuideBody } from './GuideCard';
import { ladderRungs, nextOpen, type GuideKind, type Rung } from './guide';
import { BulbIcon, CloseIcon } from './guideIcons';

/**
 * Trạng thái của bậc cuối (gợi ý AI có sẵn, `HintPanel`): `off` là không có (giáo viên không bật, AI tắt hay phụ huynh không cho); `before` là chưa nộp bài sai nên AI chưa gợi ý được
 * (api đòi lần nộp gần nhất sai: `HINT_NEEDS_WRONG_ATTEMPT`); `after` là đã nộp sai, khung gợi ý AI đang nằm dưới phần kết quả.
 */
export type AiRung = 'off' | 'before' | 'after';

/**
 * Nút bóng đèn "Gợi ý" trong lúc làm bài thực hành có Bí kíp, và tờ gợi ý (hộp `<dialog>` gốc: khoá tiêu điểm, Esc đóng, trả tiêu điểm về nút). Gợi ý đi từng bậc, mỗi lần em bấm "Gợi ý tiếp" mới
 * mở thêm một bậc (xem `ladderRungs`): 1 mở lại Bí kíp, 2 là hai gợi ý đầu, 3 là gợi ý thứ ba, 4 nhắc gợi ý AI (luật Kim cương cũ do `HintPanel` giữ, không đổi). Bậc đã mở giữ nguyên khi đóng
 * rồi mở lại tờ trong cùng lần làm bài.
 */
export function HintLadder({ guide, kind, id, ai }: { guide: Guide; kind: GuideKind; id: string; ai: AiRung }) {
  const t = useTranslations('student.guide');
  const rungs = ladderRungs(guide, ai !== 'off');
  const [sheet, setSheet] = useState(false);
  // Số bậc đã mở (0 là chưa bấm lần nào). Bấm bóng đèn lần đầu mở bậc 1.
  const [opened, setOpened] = useState(0);
  const dialog = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const node = dialog.current;
    if (!node) return;
    if (sheet && !node.open) node.showModal();
    if (!sheet && node.open) node.close();
  }, [sheet]);

  const shown = Math.min(Math.max(opened, 1), rungs.length);
  const more = shown < rungs.length ? rungs[shown] : undefined;

  return (
    <>
      <button
        type="button"
        aria-haspopup="dialog"
        onClick={() => {
          setOpened((n) => Math.max(n, 1));
          setSheet(true);
        }}
        className={`inline-flex h-12 touch-manipulation items-center gap-2 self-end rounded-2xl border-2 border-site-orange bg-site-orange-soft px-4 font-display text-base font-bold text-site-orange-ink transition-transform duration-[120ms] active:translate-y-0.5 motion-reduce:transition-none ${FOCUS}`}
      >
        <BulbIcon />
        {opened > 0 ? t('hintButtonCount', { n: shown, total: rungs.length }) : t('hintButton')}
      </button>
      <dialog
        ref={dialog}
        onClose={() => setSheet(false)}
        aria-labelledby={`hint-title-${id}`}
        className="m-auto mb-0 max-h-[90dvh] w-full max-w-[760px] overflow-y-auto rounded-t-3xl border-[3px] border-site-lift bg-white p-0 text-site-text backdrop:bg-black/50 sm:mb-auto sm:rounded-3xl"
      >
        {sheet ? (
          <div className="flex flex-col gap-4 p-4 pb-[max(env(safe-area-inset-bottom),1rem)] sm:p-6">
            <div className="flex items-center justify-between gap-3">
              <h2 id={`hint-title-${id}`} className="flex items-center gap-2 font-display text-2xl font-bold text-site-ink">
                <span className="grid size-10 place-items-center rounded-full bg-site-orange-soft text-site-orange-ink">
                  <BulbIcon />
                </span>
                {t('sheetTitle')}
              </h2>
              <button type="button" aria-label={t('close')} onClick={() => setSheet(false)} className={`grid size-12 shrink-0 touch-manipulation place-items-center rounded-full text-site-text-2 hover:bg-site-paper-2 ${FOCUS}`}>
                <CloseIcon />
              </button>
            </div>
            <ol className="flex flex-col gap-4">
              {rungs.slice(0, shown).map((rung, index) => (
                <li key={`${rung.kind}-${index}`} className="rounded-2xl border-2 border-site-line p-3 sm:p-4">
                  <p className="font-display text-base font-bold text-site-cyan-ink">{t(`rung.${rung.kind}`, { n: index + 1 })}</p>
                  <div className="mt-2">
                    <RungView rung={rung} guide={guide} kind={kind} id={`${id}-${index}`} ai={ai} />
                  </div>
                </li>
              ))}
            </ol>
            {more ? (
              <button type="button" onClick={() => setOpened(nextOpen(shown, rungs.length))} className={`h-14 w-full touch-manipulation rounded-2xl bg-site-navy px-5 font-display text-lg font-bold text-white shadow-[0_4px_0_var(--site-navy-deep)] active:translate-y-0.5 active:shadow-[0_2px_0_var(--site-navy-deep)] ${FOCUS}`}>
                {t(`more.${more.kind}`)}
              </button>
            ) : (
              <p role="status" className="text-center text-[15px] font-medium text-site-text-2">
                {t('allShown')}
              </p>
            )}
          </div>
        ) : null}
      </dialog>
    </>
  );
}

function RungView({ rung, guide, kind, id, ai }: { rung: Rung; guide: Guide; kind: GuideKind; id: string; ai: AiRung }) {
  const t = useTranslations('student.guide');
  switch (rung.kind) {
    case 'guide':
      // Mở lại Bí kíp: không tự đọc lại thành tiếng (em bấm loa nếu muốn nghe).
      return <GuideBody guide={{ ...guide, autoplay: false }} kind={kind} id={id} />;
    case 'hints':
      return (
        <ul className="flex flex-col gap-3">
          {rung.hints.map((hint, i) => (
            <li key={`${i}-${hint.text.slice(0, 16)}`} className="flex items-start gap-3">
              <p className="min-w-0 flex-1 text-lg leading-relaxed text-site-ink">{hint.text}</p>
              {hint.speak ? <SpeakButton large item={{ id: `hint-${id}-${i}`, markdown: hint.text, lang: hint.lang, audioUrl: hint.audioUrl }} /> : null}
            </li>
          ))}
        </ul>
      );
    case 'ai':
      return <p className="text-lg leading-relaxed text-site-ink">{ai === 'after' ? t('ai.after') : t('ai.before')}</p>;
  }
}
