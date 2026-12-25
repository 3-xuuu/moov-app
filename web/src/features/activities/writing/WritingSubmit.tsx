'use client';

import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { BTN_ORANGE, FOCUS } from '@/features/student/ui/hub/styles';
import { ShortfallDialog } from './ShortfallDialog';
import { ShortfallText, useShortfallTitle } from './ShortfallText';
import { writingStatus } from './words';

/** Nút xong của bài viết trong bài học thường: chưa đủ số chữ thì không mang màu nút chính và hỏi lại trước khi nộp. */
export function WritingSubmit({ text, minWords, label, disabled, onSubmit }: { text: string; minWords: number | null; label: string; disabled: boolean; onSubmit: () => void }) {
  const t = useTranslations('student.writingRoom');
  const title = useShortfallTitle();
  const [asking, setAsking] = useState(false);
  const short = writingStatus(text, minWords) === 'doing';
  const drafts = [{ id: 'lesson', title: t('answerLabel'), text, minWords }];
  return (
    <>
      <button
        type="button"
        disabled={disabled}
        onClick={() => (short ? setAsking(true) : onSubmit())}
        className={`w-full disabled:opacity-50 sm:w-auto sm:min-w-64 ${short ? `h-14 touch-manipulation rounded-2xl border-2 border-site-lift bg-white px-7 font-display text-lg font-bold text-site-ink ${FOCUS}` : BTN_ORANGE}`}
      >
        {label}
      </button>
      {asking ? (
        <ShortfallDialog
          title={title(drafts)}
          keepLabel={t('dialog.keep')}
          confirmLabel={t('dialog.submit')}
          onKeep={() => setAsking(false)}
          onConfirm={() => {
            setAsking(false);
            onSubmit();
          }}
        >
          <ShortfallText short={drafts} />
          <p>{t('dialog.lesson')}</p>
        </ShortfallDialog>
      ) : null}
    </>
  );
}
