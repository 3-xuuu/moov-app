'use client';

import { useTranslations } from 'next-intl';
import { useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { InlineForm } from './InlineForm';
import { courseKey, fetchCourseTree, findLesson, type CourseTree } from './courseTree';

const TITLE_MAX = 200;

/**
 * Đổi tên và xoá bài học, ở trang chi tiết của bài (trình soạn bài học và màn soạn đề), không còn ở dòng bài học của Studio: Studio chỉ
 * có lối vào "Soạn bài". Đổi tên giữ nguyên loại và giờ làm bài (api đòi gửi cả hai); xoá hai bước, nói rõ mất bao nhiêu bài tập.
 *
 * @param run ghi vào cây của khoá (`useCourseEdit`), trả `true` khi lưu được
 * @param onDeleted gọi sau khi xoá xong: bài học không còn nữa, màn phải rời đi
 */
export function LessonActions({
  courseId,
  lessonId,
  title,
  kind,
  timeLimitMinutes,
  activityCount,
  busy,
  run,
  onDeletingChange,
  onDeleted,
}: {
  courseId: string;
  lessonId: string;
  title: string;
  kind: string;
  timeLimitMinutes: number | undefined;
  activityCount: number;
  busy: boolean;
  run: (call: () => Promise<CourseTree>) => Promise<boolean>;
  /** Gọi trước khi xoá (true) và khi xoá xong hay hỏng (false): màn cha tạm ngừng lưu nốt các form đang mở. */
  onDeletingChange?: (deleting: boolean) => void;
  onDeleted: () => void;
}) {
  const t = useTranslations('centerAdmin.studio');
  const queryClient = useQueryClient();
  const [renaming, setRenaming] = useState(false);
  const [confirming, setConfirming] = useState(false);

  if (renaming) {
    return (
      <div className="max-w-xl">
        <InlineForm
          label={t('lessonTitle')}
          initial={title}
          maxLength={TITLE_MAX}
          submitLabel={t('save')}
          pending={busy}
          autoFocus
          onSubmit={(next) => {
            // Đọc lại loại và giờ làm bài ngay trước khi gửi: api đòi gửi cả hai, bản trong cache có thể cũ (người khác vừa đổi giờ thi).
            void run(async () => {
              const fresh = findLesson(await queryClient.fetchQuery({ queryKey: courseKey(courseId), queryFn: () => fetchCourseTree(courseId), staleTime: 0 }), lessonId)?.lesson;
              return api.patch<CourseTree>(`/api/admin/courses/${courseId}/lessons/${lessonId}`, {
                title: next,
                kind: fresh?.kind ?? kind,
                timeLimitMinutes: fresh?.timeLimitMinutes ?? timeLimitMinutes,
              });
            }).then((ok) => {
              if (ok) setRenaming(false);
            });
          }}
          onCancel={() => setRenaming(false)}
        />
      </div>
    );
  }

  return (
    <div className="flex flex-wrap items-center gap-1">
      <Button variant="ghost" className="h-11" onClick={() => setRenaming(true)}>
        {t('renameLesson')}
      </Button>
      {confirming ? (
        <>
          <Button
            variant="danger"
            className="h-11"
            pending={busy}
            onClick={() => {
              setConfirming(false);
              onDeletingChange?.(true);
              void run(() => api.del<CourseTree>(`/api/admin/courses/${courseId}/lessons/${lessonId}`)).then((ok) => {
                if (ok) onDeleted();
                else onDeletingChange?.(false);
              });
            }}
          >
            {t('confirmDeleteLesson', { title, count: activityCount })}
          </Button>
          <Button className="h-11" onClick={() => setConfirming(false)}>
            {t('cancel')}
          </Button>
        </>
      ) : (
        <Button variant="ghost" className="h-11 text-negative" onClick={() => setConfirming(true)}>
          {t('deleteLesson')}
        </Button>
      )}
    </div>
  );
}
