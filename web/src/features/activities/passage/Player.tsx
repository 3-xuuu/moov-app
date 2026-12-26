'use client';

import { useTranslations } from 'next-intl';
import { BlockView } from '../BlockView';
import type { PlayerProps } from '../player';
import { QuestionList } from './questions';

/** PASSAGE (B25, IELTS và TOEIC): bài đọc hay bài nghe ở trên, các câu con ở dưới (`QuestionList`). */
export function PassagePlayer({ activity, feedback, onChange, initial }: PlayerProps<'PASSAGE'>) {
  const t = useTranslations('student.learn.passage');
  return (
    <div className="flex flex-col gap-5">
      <BlockView blocks={activity.blocks} />
      <QuestionList questions={activity.questions} feedback={feedback} onChange={onChange} initial={initial} tfngLabel={(value) => t(`tfng.${value}`)} />
    </div>
  );
}
