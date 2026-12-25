'use client';

import { useTranslations } from 'next-intl';
import { flushSync } from 'react-dom';
import { ShortfallDialog } from '@/features/activities/writing/ShortfallDialog';
import { ShortfallText, useShortfallTitle, type WritingDraft } from '@/features/activities/writing/ShortfallText';
import { clockText } from './clock';

/** Hộp hỏi lại của đề trộn nhiều loại câu khi còn bài viết thiếu chữ. "Viết tiếp" mở phần có bài đó và đưa con trỏ vào ô viết. */
export function WritingConfirm({
  short,
  otherBlank,
  last,
  seconds,
  onKeep,
  onConfirm,
}: {
  short: (WritingDraft & { section: number })[];
  /** Số câu khác (không nằm trong `short`) chưa làm. */
  otherBlank: number;
  last: boolean;
  seconds: number | null;
  onKeep: (section: number) => void;
  onConfirm: () => void;
}) {
  const t = useTranslations('student.writingRoom.dialog');
  const title = useShortfallTitle();
  const [first] = short;
  return (
    <ShortfallDialog
      title={title(short)}
      keepLabel={t('keep')}
      confirmLabel={t(last ? 'submit' : 'goNext')}
      onKeep={() => {
        if (!first) return;
        flushSync(() => onKeep(first.section));
        document.querySelector<HTMLTextAreaElement>(`#q-${first.id} textarea`)?.focus();
      }}
      onConfirm={onConfirm}
    >
      <ShortfallText short={short} />
      {otherBlank > 0 ? <p>{t('others', { n: otherBlank })}</p> : null}
      <p>{t(last ? 'final' : 'locked')}</p>
      {seconds !== null && seconds > 0 ? <p className="num text-site-muted">{t.rich('time', { time: clockText(seconds), b: (chunk) => <b>{chunk}</b> })}</p> : null}
    </ShortfallDialog>
  );
}
