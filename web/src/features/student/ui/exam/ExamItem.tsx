'use client';

import { ContentPlayer } from '@/features/activities/content/Player';
import { DialoguePlayer } from '@/features/activities/dialogue/Player';
import { FillBlankPlayer } from '@/features/activities/fill-blank/Player';
import { FlashcardPlayer } from '@/features/activities/flashcard/Player';
import { MatchPlayer } from '@/features/activities/match/Player';
import { McqPlayer } from '@/features/activities/mcq/Player';
import { NumericPlayer } from '@/features/activities/numeric/Player';
import { OrderPlayer } from '@/features/activities/order/Player';
import { WritingPlayer } from '@/features/activities/writing/Player';
import type { Activity, Answer } from '@/features/activities/types';

/**
 * Một bài trong đề thi: chỉ player, không nút nộp, không phản hồi (giữa lúc thi không đáp án nào được đi ra, AGENTS.md mục
 * "Làm bài thi"). Player báo câu trả lời qua `onChange` (null khi chưa đủ định dạng: api chỉ nhận câu trả lời đủ).
 */
export function ExamItem({ activity, initial, onChange }: { activity: Activity; initial: Answer | null; onChange: (answer: Answer | null) => void }) {
  const props = { feedback: null, onChange, initial };
  switch (activity.type) {
    case 'CONTENT':
      return <ContentPlayer {...props} activity={activity} />;
    case 'FLASHCARD':
      return <FlashcardPlayer {...props} activity={activity} />;
    case 'MCQ':
      return <McqPlayer {...props} activity={activity} />;
    case 'FILL_BLANK':
      return <FillBlankPlayer {...props} activity={activity} />;
    case 'MATCH':
      return <MatchPlayer {...props} activity={activity} />;
    case 'ORDER':
      return <OrderPlayer {...props} activity={activity} />;
    case 'NUMERIC':
      return <NumericPlayer {...props} activity={activity} />;
    case 'DIALOGUE':
      return <DialoguePlayer {...props} activity={activity} />;
    case 'WRITING':
      return <WritingPlayer {...props} activity={activity} />;
  }
}
