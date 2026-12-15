import { BlockView } from '../BlockView';
import type { PlayerProps } from '../player';
import { StoryPlayer } from '../story/StoryPlayer';
import { isStory } from '../story/scenes';

/**
 * CONTENT: chỉ đọc. Không có câu trả lời; nộp `{}` nghĩa là đã xem xong (runner lo). Có SAY hay STEP thì là bài dẫn chuyện (`StoryPlayer`, Nhóm 13): `onStoryDone` được gọi khi em bấm nút ở màn cuối
 * (người gọi không đưa thì không làm gì: xem trước ở Studio, đề thi). Không có thì hiện như cũ.
 */
export function ContentPlayer({ activity, onStoryDone, storyFinished }: PlayerProps<'CONTENT'> & { onStoryDone?: () => void; storyFinished?: boolean }) {
  if (isStory(activity.blocks)) return <StoryPlayer blocks={activity.blocks} onDone={onStoryDone ?? (() => undefined)} finished={storyFinished} />;
  return <BlockView blocks={activity.blocks} />;
}
