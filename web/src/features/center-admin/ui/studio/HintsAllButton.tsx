'use client';

import { useTranslations } from 'next-intl';
import { isActivityType, isHintable } from '@/features/activities/editor/model';
import { api } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import type { ActivityNode, CourseTree } from './courseTree';

/**
 * "Bật gợi ý AI cho tất cả" (Studio): bật hoặc tắt Auto-Hint một lần cho mọi bài tập có thể có gợi ý của khoá (hay của một bài học), thay cho việc mở từng bài tập mà gạt công tắc.
 * Chỉ tính bài thuộc loại có gợi ý và nằm ngoài đề thi (cùng luật với api `ActivityService.setHints`). Chưa bật hết thì nút BẬT cho tất cả; bật hết rồi thì nút TẮT cho tất cả.
 *
 * @param activities các bài tập của phạm vi (khoá hay bài học), đã bỏ bài học loại EXAM
 * @param lessonId có thì chỉ đổi bài học đó, không thì cả khoá
 */
export function HintsAllButton({
  courseId,
  lessonId,
  activities,
  busy,
  run,
}: {
  courseId: string;
  lessonId?: string;
  activities: ActivityNode[];
  busy: boolean;
  run: (call: () => Promise<CourseTree>) => Promise<boolean>;
}) {
  const t = useTranslations('centerAdmin.studio.hintsAll');
  const eligible = activities.filter((activity) => isActivityType(activity.type) && isHintable(activity.type, false));
  if (eligible.length === 0) return null;
  const on = eligible.filter((activity) => activity.hintEnabled).length;
  const allOn = on === eligible.length;
  const scope = lessonId ? 'lesson' : 'course';
  return (
    <Button
      disabled={busy}
      title={t(`${scope}.hint`)}
      onClick={() => void run(() => api.put<CourseTree>(`/api/admin/courses/${courseId}/hints`, { enabled: !allOn, lessonId }))}
    >
      {allOn ? t('turnOff', { count: eligible.length }) : t('turnOn', { on, total: eligible.length })}
    </Button>
  );
}
