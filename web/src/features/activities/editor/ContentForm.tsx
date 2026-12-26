'use client';

import { CodeGridEditor } from '../code-grid/Editor';
import { CodeTextEditor } from '../code-text/Editor';
import { ContentEditor } from '../content/Editor';
import { DialogueEditor } from '../dialogue/Editor';
import { FillBlankEditor } from '../fill-blank/Editor';
import { FlashcardEditor } from '../flashcard/Editor';
import { MatchEditor } from '../match/Editor';
import { JrEditor } from '../jr/Editor';
import { McqEditor } from '../mcq/Editor';
import { NumericEditor } from '../numeric/Editor';
import { OrderEditor } from '../order/Editor';
import { PassageEditor } from '../passage/Editor';
import { ListeningEditor } from '../listening/Editor';
import { SpeakingEditor } from '../speaking/Editor';
import { TalkEditor } from '../talk/Editor';
import { WritingEditor } from '../writing/Editor';
import { AppBuilderEditor } from '@/features/workshop/Editor';
import { StageEditor } from '../stage/Editor';
import type { EContent } from './model';

/**
 * Trình soạn nội dung theo loại bài: một chỗ chọn editor cho Studio (cột thuộc tính) và màn sửa bản dịch. Editor nào cũng nhận nội dung ĐÚNG loại
 * của nó và trả nội dung mới.
 */
export function ActivityContentForm({ content, onChange }: { content: EContent; onChange: (content: EContent) => void }) {
  switch (content.type) {
    case 'CONTENT':
      return <ContentEditor content={content} onChange={onChange} />;
    case 'FLASHCARD':
      return <FlashcardEditor content={content} onChange={onChange} />;
    case 'MCQ':
      return <McqEditor content={content} onChange={onChange} />;
    case 'FILL_BLANK':
      return <FillBlankEditor content={content} onChange={onChange} />;
    case 'MATCH':
      return <MatchEditor content={content} onChange={onChange} />;
    case 'ORDER':
      return <OrderEditor content={content} onChange={onChange} />;
    case 'NUMERIC':
      return <NumericEditor content={content} onChange={onChange} />;
    case 'DIALOGUE':
      return <DialogueEditor content={content} onChange={onChange} />;
    case 'WRITING':
      return <WritingEditor content={content} onChange={onChange} />;
    case 'SPEAKING':
      return <SpeakingEditor content={content} onChange={onChange} />;
    case 'TALK':
      return <TalkEditor content={content} onChange={onChange} />;
    case 'CODE_GRID':
      return <CodeGridEditor content={content} onChange={onChange} />;
    case 'PASSAGE':
      return <PassageEditor content={content} onChange={onChange} />;
    case 'LISTENING':
      return <ListeningEditor content={content} onChange={onChange} />;
    case 'CODE_TEXT':
      return <CodeTextEditor content={content} onChange={onChange} />;
    case 'APP_BUILDER':
      return <AppBuilderEditor content={content} onChange={onChange} />;
    case 'BLOCK_STAGE':
      return <StageEditor content={content} onChange={onChange} />;
    case 'BLOCK_JR':
      return <JrEditor content={content} onChange={onChange} />;
  }
}
