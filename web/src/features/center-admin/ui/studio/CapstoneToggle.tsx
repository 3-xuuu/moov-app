'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { api } from '@/shared/api/http';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Flag = { capstone?: boolean };

/**
 * Đánh dấu bài học là dự án tốt nghiệp của khoá (Nhóm 11, K5c): học sinh nộp dự án trong bài này kèm mô tả, giáo viên chấm bốn tiêu chí, và chứng chỉ chỉ cấp khi dự án được duyệt. Mỗi khoá tối đa một
 * bài; bài phải chứa ít nhất một bài dự án (Sân khấu Bé, Sân khấu Khối hay Xưởng App), api kiểm khi xuất bản.
 */
export function CapstoneToggle({ courseId, lessonId, onChanged }: { courseId: string; lessonId: string; onChanged: () => void }) {
  const t = useTranslations('centerAdmin.studio.capstone');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const key = ['admin', 'capstone-flag', courseId, lessonId] as const;
  const flag = useQuery({ queryKey: key, queryFn: () => api.get<Flag>(`/api/admin/courses/${courseId}/lessons/${lessonId}/capstone`) });
  const save = useMutation({
    mutationFn: (capstone: boolean) => api.put<Flag>(`/api/admin/courses/${courseId}/lessons/${lessonId}/capstone`, { capstone }),
    onSuccess: (data) => {
      queryClient.setQueryData(key, data);
      onChanged();
    },
  });
  if (flag.isPending || flag.isError) return null;
  return (
    <div className="mt-3 rounded-[var(--radius-card)] border border-border bg-surface p-3">
      <label className="flex min-h-10 items-center gap-2 text-sm font-medium">
        <input
          type="checkbox"
          checked={flag.data?.capstone ?? false}
          disabled={save.isPending}
          onChange={(event) => save.mutate(event.target.checked)}
          className="size-5 accent-[var(--accent)]"
        />
        {t('label')}
      </label>
      <p className="ml-7 text-xs text-muted">{t('hint')}</p>
      {save.isError ? <div className="mt-2"><Notice tone="error">{errorText(save.error)}</Notice></div> : null}
    </div>
  );
}
