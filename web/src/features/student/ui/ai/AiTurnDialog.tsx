'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useEffect, useId, useRef } from 'react';
import { UsersIcon } from '@/shared/ui/icons';
import { FOCUS } from '../hub/styles';
import { AskParents } from './AskParents';
import type { Reason, TurnSpec } from './turnRules';

/** `ask`: hỏi em có dùng Kim cương không. `broke`: không đủ Kim cương. */
export type TurnPrompt = {
  kind: 'ask' | 'broke';
  what: TurnSpec['what'];
  reason: Reason;
  cost: number;
  balance: number;
  freeDaily: number;
  answer: (agreed: boolean) => void;
};

const SECONDARY = `flex min-h-13 touch-manipulation items-center justify-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-6 font-display text-lg font-bold text-site-ink ${FOCUS}`;
const PRIMARY = `flex min-h-13 touch-manipulation items-center justify-center gap-2 rounded-2xl bg-site-orange px-6 font-display text-lg font-bold text-site-night shadow-[0_5px_0_var(--site-orange-edge)] ${FOCUS}`;

/**
 * Hộp hỏi khi hết lượt AI miễn phí (mockup 90, khung C và E): `<dialog>` gốc lo khoá focus và Esc (= không dùng gì), điện thoại bám đáy. Focus vào nút KHÔNG tốn Kim cương,
 * để phím Enter bấm vội không tiêu gì. Sự kiện đóng và phím không được lọt lên tờ Gợi ý, tờ Buddy đang chứa nút.
 */
export function AiTurnDialog({ prompt }: { prompt: TurnPrompt }) {
  const t = useTranslations('student.ai.turn');
  const dialog = useRef<HTMLDialogElement>(null);
  const safe = useRef<HTMLButtonElement>(null);
  const titleId = useId();
  const textId = useId();
  const { kind, what, reason, cost, balance, freeDaily, answer } = prompt;

  useEffect(() => {
    const node = dialog.current;
    if (node && !node.open) node.showModal();
    safe.current?.focus();
    return () => node?.close();
  }, []);

  const title = kind === 'broke' && reason === 'DAILY' ? t('broke.title', { n: freeDaily }) : t(`title.${reason}`);
  return (
    <dialog
      ref={dialog}
      data-no-lookup
      aria-labelledby={titleId}
      aria-describedby={textId}
      onCancel={(event) => {
        event.preventDefault();
        event.stopPropagation();
        answer(false);
      }}
      onClose={(event) => event.stopPropagation()}
      onClick={(event) => event.stopPropagation()}
      onKeyDown={(event) => event.stopPropagation()}
      className="m-auto mb-0 max-h-[90dvh] w-full max-w-full overflow-y-auto overscroll-contain rounded-t-3xl bg-white px-5 pt-3 pb-[max(env(safe-area-inset-bottom),1.25rem)] text-center text-site-text backdrop:bg-[rgba(11,31,68,0.55)] sm:mb-auto sm:w-[min(92vw,560px)] sm:rounded-3xl sm:p-8"
    >
      <span aria-hidden="true" className="mx-auto mb-4 block h-1.5 w-11 rounded-full bg-site-lift sm:hidden" />
      <h2 id={titleId} className="font-display text-[22px] leading-tight font-bold text-balance text-site-ink">
        {title}
      </h2>
      <div id={textId} className="mt-2.5 flex flex-col gap-2 text-[17px] text-balance text-site-ink">
        {kind === 'ask' ? (
          <p>
            {t.rich(`ask.${what}`, {
              cost,
              balance,
              b: (chunks) => <strong className="whitespace-nowrap">{chunks}</strong>,
              gem: () => <img src="/site/icon-gem.webp" alt="" width={24} height={24} className="ml-1 inline-block size-6 align-text-bottom" />,
            })}
          </p>
        ) : (
          <>
            <p>{t(`broke.text.${reason}`)}</p>
            <p>{t('broke.carryOn')}</p>
          </>
        )}
      </div>
      {kind === 'ask' ? (
        <>
          <div className="mt-6 flex flex-col-reverse gap-3.5 sm:flex-row">
            <button ref={safe} type="button" onClick={() => answer(false)} className={`${SECONDARY} sm:flex-1`}>
              {t(reason === 'DAILY' && freeDaily > 0 ? 'later' : 'notNow')}
            </button>
            <button type="button" onClick={() => answer(true)} className={`${PRIMARY} sm:flex-1`}>
              {t('use')}
            </button>
          </div>
          <p className="mt-4 text-sm text-balance text-site-text-2">{t('once')}</p>
        </>
      ) : (
        <div className="mt-6 flex flex-col gap-1">
          <button ref={safe} type="button" onClick={() => answer(false)} className={PRIMARY}>
            {t('broke.carryOnButton')}
          </button>
          <AskParents
            label={
              <>
                <UsersIcon />
                {t('broke.parents')}
              </>
            }
            buttonClassName={`${SECONDARY} mt-3 w-full disabled:opacity-60`}
          />
        </div>
      )}
    </dialog>
  );
}
