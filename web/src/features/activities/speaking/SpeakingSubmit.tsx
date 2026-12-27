'use client';

import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { MicIcon } from '@/features/student/ui/hub/icons';
import { BTN_ORANGE, FOCUS } from '@/features/student/ui/hub/styles';
import { ShortfallDialog } from '../writing/ShortfallDialog';

/** Nút nộp của bài luyện nói: còn câu chưa đọc (tính 0 điểm) thì không mang màu nút chính và hỏi lại trước khi nộp. */
export function SpeakingSubmit({ unread, total, label, disabled, busy, onSubmit }: { unread: number; total: number; label: string; disabled: boolean; busy: boolean; onSubmit: () => void }) {
  const t = useTranslations('student.learn.speaking.unread');
  const [asking, setAsking] = useState(false);
  return (
    <>
      {unread > 0 ? <p className="num mr-auto font-display text-[15px] font-semibold text-site-text-2">{t('progress', { done: total - unread, total })}</p> : null}
      <button
        type="button"
        disabled={disabled}
        aria-busy={busy}
        onClick={() => (unread > 0 ? setAsking(true) : onSubmit())}
        className={`w-full disabled:opacity-50 sm:w-auto sm:min-w-64 ${unread > 0 ? `h-14 touch-manipulation rounded-2xl border-2 border-site-lift bg-white px-7 font-display text-lg font-bold text-site-ink ${FOCUS}` : BTN_ORANGE}`}
      >
        {label}
      </button>
      {asking ? (
        <ShortfallDialog
          title={t('title', { n: unread })}
          keepLabel={t('keep')}
          keepIcon={<MicIcon />}
          confirmLabel={t('submit')}
          onKeep={() => setAsking(false)}
          onConfirm={() => {
            setAsking(false);
            onSubmit();
          }}
        >
          <p>{t('text')}</p>
        </ShortfallDialog>
      ) : null}
    </>
  );
}
