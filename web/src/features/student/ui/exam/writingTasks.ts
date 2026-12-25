import { parseActivity } from '@/features/activities/types';
import type { Block } from '@/features/activities/types';
import { shortOnes } from '@/features/activities/writing/ShortfallText';
import type { ExamActivity } from './model';

export type RoomTask = { id: string; title: string; section: number; prompt: Block[]; minWords: number | null; maxWords: number | null };

/**
 * Bài viết trong các câu đang hiện của đề. `whole`: chỉ toàn bài viết (mở phòng viết). `short`: bài đòi số chữ tối thiểu mà em chưa viết đủ (hỏi lại lúc nộp, nút nộp không mang màu nút chính).
 */
export function writingOf(questions: { activity: ExamActivity; section: number }[], text: (id: string) => string) {
  const tasks: RoomTask[] = questions.flatMap(({ activity, section }) => {
    const parsed = parseActivity(activity.type, activity.content);
    return parsed?.type === 'WRITING' ? [{ id: activity.id ?? '', title: activity.title ?? '', section, prompt: parsed.prompt, minWords: parsed.minWords, maxWords: parsed.maxWords }] : [];
  });
  const short = shortOnes(tasks.filter((task) => task.minWords !== null).map((task) => ({ ...task, text: text(task.id) })));
  return { tasks, short, whole: tasks.length > 0 && tasks.length === questions.length };
}
