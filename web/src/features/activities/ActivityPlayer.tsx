'use client';

import type { MutableRefObject } from 'react';

import { CodeGridPlayer } from './code-grid/Player';
import { CodeTextPlayer } from './code-text/Player';
import { AppBuilderPlayer } from '../workshop/AppBuilderPlayer';
import { BlockStagePlayer } from './stage/Player';
import { BlockJrPlayer } from './jr/Player';
import { ContentPlayer } from './content/Player';
import { DialoguePlayer } from './dialogue/Player';
import { FillBlankPlayer } from './fill-blank/Player';
import { FlashcardPlayer } from './flashcard/Player';
import { MatchPlayer } from './match/Player';
import { McqPlayer } from './mcq/Player';
import { NumericPlayer } from './numeric/Player';
import { OrderPlayer } from './order/Player';
import { PassagePlayer } from './passage/Player';
import { ListeningPlayer } from './listening/Player';
import type { ListeningPlays } from './listening/plays';
import { SpeakingPlayer } from './speaking/Player';
import { TalkPreview } from './talk/Player';
import { WritingPlayer } from './writing/Player';
import type { SpeakingContext } from '@/features/student/ui/ai/ai';
import type { Activity, Answer } from './types';

/**
 * Chỉ player của một bài tập, không nút nộp, không phản hồi. Dùng ở phòng thi (giữa lúc thi không đáp án nào được đi ra,
 * AGENTS.md mục "Làm bài thi") và ở xem trước bài của Kho Moov (bài đã bỏ đáp án, không nộp). Player báo câu trả lời qua
 * `onChange` (null khi chưa đủ định dạng: api chỉ nhận câu trả lời đủ).
 */
export function ActivityPlayer({
  activity,
  initial,
  onChange,
  speaking,
  project,
  listening,
}: {
  activity: Activity;
  initial: Answer | null;
  onChange: (answer: Answer | null) => void;
  /** Chỉ bài SPEAKING: khoá học và lần thi để chấm phát âm; không có thì chỉ nghe mẫu (xem trước). */
  speaking?: SpeakingContext;
  /**
   * Phần thực hành của đề chứng chỉ (Nhóm 11, K5c phần B): bài dự án mở trình soạn thật (có `context`) và lưu bằng endpoint dự án của bài, nên phải có khoá, bài và hàm "lưu nốt" để đề gọi trước
   * khi sang phần kế hay nộp. Không có thì là xem trước ở Studio.
   */
  project?: { courseId: string; activityId: string; flushRef: MutableRefObject<(() => Promise<void>) | null> };
  /** Chỉ bài LISTENING ở đề thi: máy chủ đếm lượt nghe. Không có là xem trước (đếm trong player). */
  listening?: ListeningPlays;
}) {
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
    case 'SPEAKING':
      return <SpeakingPlayer {...props} activity={activity} speaking={speaking} />;
    case 'TALK':
      return <TalkPreview activity={activity} />;
    case 'CODE_GRID':
      return <CodeGridPlayer {...props} activity={activity} />;
    case 'PASSAGE':
      return <PassagePlayer {...props} activity={activity} />;
    case 'LISTENING':
      return <ListeningPlayer {...props} activity={activity} plays={listening} />;
    case 'CODE_TEXT':
      return <CodeTextPlayer {...props} activity={activity} />;
    case 'BLOCK_STAGE':
      // Xem trước ở Studio: chỉ đề và tiêu chí, không mở trình soạn (không có `context`).
      return project ? <BlockStagePlayer {...props} activity={activity} context={{ courseId: project.courseId, activityId: project.activityId }} flushRef={project.flushRef} /> : <BlockStagePlayer {...props} activity={activity} />;
    case 'BLOCK_JR':
      // Xem trước ở Studio: chỉ đề và tiêu chí (trình soạn cần dự án của một em, không có ở đây).
      return project ? <BlockJrPlayer {...props} activity={activity} context={{ courseId: project.courseId, activityId: project.activityId }} flushRef={project.flushRef} /> : <BlockJrPlayer {...props} activity={activity} />;
    case 'APP_BUILDER':
      // Xem trước ở Studio: dự án mẫu đổi thì dựng lại (người chơi giữ dự án trong state, không tự đồng bộ với bản mẫu).
      return project ? <AppBuilderPlayer {...props} activity={activity} context={{ courseId: project.courseId, activityId: project.activityId }} flushRef={project.flushRef} /> : <AppBuilderPlayer key={JSON.stringify([activity.template, activity.rubric])} {...props} activity={activity} />;
  }
}
