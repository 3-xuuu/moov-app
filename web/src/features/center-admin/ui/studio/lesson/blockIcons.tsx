import type { ReactNode } from 'react';
import type { ActivityType } from '@/features/activities/editor/model';
import { BookIcon, ChartIcon, CheckIcon, CodeIcon, LibraryIcon, PhoneIcon, ListIcon, MicIcon, ReceiptIcon, RefreshIcon, JrStageIcon, StageIcon, SwordsIcon, UsersIcon, VolumeIcon } from '@/shared/ui/icons';

/** Biểu tượng của từng loại bài tập, dùng ở bảng Khối và danh sách bài tập của trình soạn bài học. */
const ICONS: Record<ActivityType, () => ReactNode> = {
  CONTENT: BookIcon,
  FLASHCARD: LibraryIcon,
  MCQ: CheckIcon,
  FILL_BLANK: ListIcon,
  MATCH: RefreshIcon,
  ORDER: ChartIcon,
  NUMERIC: ReceiptIcon,
  DIALOGUE: UsersIcon,
  WRITING: BookIcon,
  SPEAKING: MicIcon,
  TALK: MicIcon,
  CODE_GRID: SwordsIcon,
  PASSAGE: BookIcon,
  LISTENING: VolumeIcon,
  CODE_TEXT: CodeIcon,
  APP_BUILDER: PhoneIcon,
  BLOCK_STAGE: StageIcon,
  BLOCK_JR: JrStageIcon,
};

export function BlockIcon({ type }: { type: ActivityType }) {
  const Icon = ICONS[type];
  return (
    <span aria-hidden="true" className="grid size-8 flex-none place-items-center rounded-[8px] bg-accent-soft text-accent-ink">
      <Icon />
    </span>
  );
}
