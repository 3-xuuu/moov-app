'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { LinkButton } from '@/shared/ui/LinkButton';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { DevicesPanel } from './DevicesPanel';
import { StudentLogin } from './StudentLogin';
import { STUDENT_ME_KEY, useStudentMe } from './useStudentMe';

type Enrollment = components['schemas']['Enrollment'];

/** Trang chính của app học sinh. Tuần 2 chỉ có danh sách khoá đã kích hoạt, nhập mã và thiết bị; màn hình học làm ở tuần 4–5. */
export function StudentHome({ centerName }: { centerName: string }) {
  const t = useTranslations('student.home');
  const queryClient = useQueryClient();
  const me = useStudentMe();
  const signOut = useMutation({
    mutationFn: () => api.post<void>('/api/student/auth/logout'),
    onSuccess: () => {
      // Xoá cả cache học bài: máy dùng chung trong nhà, em sau đăng nhập không được thấy dữ liệu của em trước.
      queryClient.removeQueries({ queryKey: ['student'] });
      queryClient.setQueryData(STUDENT_ME_KEY, null);
    },
  });

  if (me.isPending) return <p className="text-sm text-muted">…</p>;
  if (!me.data) {
    return (
      <div className="flex flex-col gap-5">
        <h1 className="text-2xl font-semibold tracking-[-0.01em]">{t('signIn')}</h1>
        <StudentLogin onLoggedIn={(session) => queryClient.setQueryData(STUDENT_ME_KEY, session)} />
      </div>
    );
  }

  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h1 className="text-2xl font-semibold tracking-[-0.01em]">{t('hello')}</h1>
        <Button variant="ghost" className="h-11" pending={signOut.isPending} onClick={() => signOut.mutate()}>
          {t('signOut')}
        </Button>
      </div>
      <Enrollments centerName={centerName} />
      <LinkButton href="/activate" className="self-start">
        {t('enter')}
      </LinkButton>
      <DevicesPanel />
    </div>
  );
}

function Enrollments({ centerName }: { centerName: string }) {
  const t = useTranslations('student.home');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const enrollments = useQuery({ queryKey: ['student', 'enrollments'], queryFn: () => api.get<Enrollment[]>('/api/student/enrollments') });
  // Không gọi /api/student/courses ở đây: mọi API học bài đi qua StudentDevices.requireActive, hàm đó giành chỗ "máy đang học"
  // và đánh dấu máy đã học (tính vào hạn mức tự xoá máy). Mở trang chủ không được làm việc đó; tiến độ hiện ở trang khoá học.
  if (enrollments.isPending) return null;
  if (enrollments.isError) return <Notice tone="error">{errorText(enrollments.error)}</Notice>;
  if (enrollments.data.length === 0) return <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('empty', { center: centerName })}</p>;

  return (
    <ul className="flex flex-col gap-3">
      {enrollments.data.map((item) => (
          <li key={item.courseId}>
            <Link
              href={`/courses/${item.courseId}`}
              className="block rounded-[var(--radius-card)] border border-border bg-surface p-4 transition-colors duration-150 hover:bg-raised focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
            >
              <div className="flex items-start justify-between gap-3">
                <span className="text-base font-semibold">{item.courseTitle}</span>
                <StatusPill tone={item.expired ? 'neutral' : 'positive'}>{item.expired ? t('expiredPill') : t('activePill')}</StatusPill>
              </div>
              <p className="num mt-1 text-sm text-muted">
                {t('until', { date: item.accessEnd ? format.dateTime(new Date(item.accessEnd), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '—' })}
              </p>
            </Link>
          </li>
      ))}
    </ul>
  );
}
