import { BlockView } from '../BlockView';
import type { PlayerProps } from '../player';

/** CONTENT: chỉ đọc. Không có câu trả lời; nộp `{}` nghĩa là đã xem xong (runner lo). */
export function ContentPlayer({ activity }: PlayerProps<'CONTENT'>) {
  return <BlockView blocks={activity.blocks} />;
}
