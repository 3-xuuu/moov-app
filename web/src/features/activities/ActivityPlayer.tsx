'use client';

import { ContentPlayer } from './content/Player';
import { DialoguePlayer } from './dialogue/Player';
import { FillBlankPlayer } from './fill-blank/Player';
import { FlashcardPlayer } from './flashcard/Player';
import { MatchPlayer } from './match/Player';
import { McqPlayer } from './mcq/Player';
import { NumericPlayer } from './numeric/Player';
import { OrderPlayer } from './order/Player';
import { WritingPlayer } from './writing/Player';
import type { Activity, Answer } from './types';

/**
 * Chỉ player của một bài tập, không nút nộp, không phản hồi. Dùng ở phòng thi (giữa lúc thi không đáp án nào được đi ra,
 * AGENTS.md mục "Làm bài thi") và ở xem trước bài của Kho Moov (bài đã bỏ đáp án, không nộp). Player báo câu trả lời qua
 * `onChange` (null khi chưa đủ định dạng: api chỉ nhận câu trả lời đủ).
 */
export function ActivityPlayer({ activity, initial, onChange }: { activity: Activity; initial: Answer | null; onChange: (answer: Answer | null) => void }) {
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
