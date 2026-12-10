'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

/**
 * Trạng thái đọc to của khoá (Nhóm 11, K8; api `ReadAloudJobs.Status`). Kiểu viết tay: schema.d.ts sinh lại cùng lúc api chạy (`npm run gen:api`).
 * Xuất bản không chờ audio: job nền dựng sau, dòng này cho giáo viên thấy đang dựng tới đâu và dựng lại được khi lỗi. Em luôn nghe được (máy đọc thay chỗ chưa có audio).
 */
type ReadAloud = {
  available: boolean;
  readAloud: boolean;
  texts: number;
  voiced: number;
  skipped: number;
  job: 'NONE' | 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED';
  errorCode: string | null;
  finishedAt: string | null;
};

const key = (courseId: string) => ['admin', 'ai', 'read-aloud', courseId] as const;
const path = (courseId: string) => `/api/admin/ai/read-aloud/courses/${courseId}`;

export function ReadAloudStatus({ courseId, publishedVersion }: { courseId: string; publishedVersion: number | null }) {
  const t = useTranslations('centerAdmin.studio.readAloud');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  // Khoá cần `publishedVersion` trong key để đọc lại ngay sau mỗi lần xuất bản (job mới vừa được xếp).
  const status = useQuery({
    queryKey: [...key(courseId), publishedVersion],
    queryFn: () => api.get<ReadAloud>(path(courseId)),
    // Đang dựng thì hỏi lại 5 giây một lần; xong thì dừng.
    refetchInterval: (query) => (query.state.data?.job === 'PENDING' || query.state.data?.job === 'RUNNING' ? 5_000 : false),
    retry: false,
  });
  const rebuild = useMutation({
    mutationFn: () => api.post<ReadAloud>(path(courseId)),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: key(courseId) }),
  });

  const data = status.data;
  // Khoá không đọc to (không có bài Sân khấu Bé), chưa xuất bản, hay hỏng: không hiện gì, màn soạn bài không báo lỗi vì một dòng phụ.
  const applicable = !!data && data.readAloud;
  const active = data?.job === 'PENDING' || data?.job === 'RUNNING';
  const missing = data ? Math.max(0, data.texts - data.voiced - data.skipped) : 0;
  let line = '';
  if (data && applicable) {
    if (!data.available && missing > 0) line = t('off');
    else if (active) line = t('running', { voiced: data.voiced, texts: data.texts });
    else if (missing === 0) line = t('ready', { texts: data.texts });
    else if (data.job === 'FAILED' && data.errorCode === 'DAILY_LIMIT') line = t('dailyLimit');
    else if (data.job === 'FAILED' && data.errorCode === 'CHAR_BUDGET') line = t('charBudget', { missing });
    else if (data.job === 'FAILED') line = t('failed', { missing });
    else line = t('missing', { missing });
  }
  const text = data && applicable && data.skipped > 0 ? `${line} ${t('skipped', { skipped: data.skipped })}` : line;

  // Vùng thông báo cho trình đọc màn hình CHỈ lên tiếng khi việc dựng vừa XONG (chuyển từ đang dựng sang kết thúc): dòng tiến độ đổi mỗi 5 giây khi hỏi lại nên không được là vùng aria-live.
  const [wasActive, setWasActive] = useState(false);
  const [announcement, setAnnouncement] = useState('');
  if (active !== wasActive) {
    setWasActive(active);
    setAnnouncement(wasActive && !active ? text : '');
  }

  if (!data || !applicable) return null;
  return (
    <div className="mt-0.5 flex flex-wrap items-center gap-x-3 gap-y-1 text-sm text-muted">
      <p>{text}</p>
      <span role="status" aria-live="polite" className="sr-only">
        {announcement}
      </span>
      {data.available && !active && missing > 0 ? (
        <Button variant="secondary" pending={rebuild.isPending} onClick={() => rebuild.mutate()}>
          {t('rebuild')}
        </Button>
      ) : null}
      {rebuild.error ? <span className="text-negative">{errorText(rebuild.error)}</span> : null}
    </div>
  );
}
