'use client';

import { useTranslations } from 'next-intl';
import { PairTabs } from '../PairTabs';
import { BookIcon, TypeIcon } from './icons';
import { countWords } from './words';

export type Pane = 'prompt' | 'write';

/** Số chữ cho tab: `45/60`, hay `45` khi đề không đòi số chữ; chưa viết gì thì không hiện. */
export function tabCount(text: string, minWords: number | null): string | undefined {
  const words = countWords(text);
  return words === 0 ? undefined : minWords === null ? String(words) : `${words}/${minWords}`;
}

/** Hai tab "Đề bài" và "Bài viết" ở khổ hẹp. `count` là số chữ đã viết, hiện trên tab để em đang đọc đề vẫn thấy (số đầy đủ kèm lời nằm ở `WordMeter`). */
export function PaneTabs({ pane, onPane, panelId, count }: { pane: Pane; onPane: (pane: Pane) => void; panelId: string; count?: string }) {
  const t = useTranslations('student.writingRoom.tabs');
  return (
    <PairTabs
      tabs={[
        { value: 'prompt', label: t('prompt'), icon: <BookIcon /> },
        { value: 'write', label: t('write'), icon: <TypeIcon />, count },
      ]}
      value={pane}
      onChange={onPane}
      panelId={panelId}
      label={t('label')}
    />
  );
}
