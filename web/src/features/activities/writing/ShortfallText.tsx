'use client';

import { useTranslations } from 'next-intl';
import { countWords, writingStatus } from './words';

export type WritingDraft = { id: string; title: string; text: string; minWords: number | null };

/** Các bài còn trống hay thiếu chữ, theo thứ tự đề. */
export function shortOnes<T extends WritingDraft>(drafts: T[]): T[] {
  return drafts.filter((draft) => writingStatus(draft.text, draft.minWords) !== 'complete');
}

/** Tiêu đề hộp hỏi lại: nói đúng bài nào thiếu bao nhiêu khi chỉ có một bài. */
export function useShortfallTitle() {
  const t = useTranslations('student.writingRoom.dialog');
  return (short: WritingDraft[]) => {
    const [only] = short;
    if (short.length !== 1 || !only) return t('titleMany', { n: short.length });
    const words = countWords(only.text);
    return words === 0 || only.minWords === null ? t('titleBlank', { title: only.title }) : t('titleShort', { title: only.title, n: only.minWords - words });
  };
}

/** Thân hộp: một bài thì "Em mới viết 147 / 250 chữ", nhiều bài thì liệt kê từng bài thiếu bao nhiêu. */
export function ShortfallText({ short }: { short: WritingDraft[] }) {
  const t = useTranslations('student.writingRoom.dialog');
  const [only] = short;
  if (short.length === 1 && only) {
    const words = countWords(only.text);
    return words > 0 && only.minWords !== null ? <p className="num">{t.rich('written', { words, min: only.minWords, b: (chunk) => <b>{chunk}</b> })}</p> : null;
  }
  return (
    <ul className="num flex flex-col gap-1">
      {short.map((draft) => {
        const words = countWords(draft.text);
        return <li key={draft.id}>{words === 0 || draft.minWords === null ? t('itemBlank', { title: draft.title }) : t('itemShort', { title: draft.title, n: draft.minWords - words, words, min: draft.minWords })}</li>;
      })}
    </ul>
  );
}
