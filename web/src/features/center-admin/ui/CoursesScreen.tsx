'use client';

import { useInfiniteQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type CoursePage = components['schemas']['PageResponseCourseView'];
type Course = components['schemas']['CourseView'];

const PAGE_SIZE = 50;
export const COURSES_KEY = ['admin', 'courses'] as const;

/** Khoá học tối thiểu (chỉ có tên) để gắn mã kích hoạt. Soạn bài trong Studio là việc của bản sau. */
export function CoursesScreen() {
  const t = useTranslations('centerAdmin.courses');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [notice, setNotice] = useState<string | null>(null);
  const [created, setCreated] = useState(0);

  const courses = useInfiniteQuery({
    queryKey: COURSES_KEY,
    queryFn: ({ pageParam }) => api.get<CoursePage>('/api/admin/courses', { page: pageParam, size: PAGE_SIZE }),
    initialPageParam: 0,
    getNextPageParam: (last) => ((last.page ?? 0) + 1) * PAGE_SIZE < (last.total ?? 0) ? (last.page ?? 0) + 1 : undefined,
  });
  const rows: Course[] = courses.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const total = courses.data?.pages[0]?.total ?? 0;

  const create = useMutation({
    mutationFn: (title: string) => api.post<Course>('/api/admin/courses', { title }),
    onSuccess: (course) => {
      setNotice(t('created', { title: course.title ?? '' }));
      // Dựng lại form để xoá ô đã nhập.
      setCreated((n) => n + 1);
      void queryClient.invalidateQueries({ queryKey: COURSES_KEY });
    },
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setNotice(null);
    create.mutate(String(new FormData(event.currentTarget).get('title')).trim());
  }

  return (
    <div className="max-w-[1120px]">
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>

      <div className="mt-6 grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_320px]">
        <form key={created} onSubmit={submit} className="rounded-[var(--radius-card)] border border-border bg-surface p-5 lg:order-2">
          <h2 className="text-base font-semibold">{t('formTitle')}</h2>
          <p className="mt-1 text-sm text-muted">{t('formHint')}</p>
          {create.isError ? (
            <div className="mt-4">
              <Notice tone="error">{errorText(create.error)}</Notice>
            </div>
          ) : null}
          <TextField className="mt-4" label={t('titleLabel')} name="title" maxLength={200} required autoComplete="off" />
          <div className="mt-4 flex justify-end">
            <Button type="submit" variant="primary" pending={create.isPending}>
              {t('add')}
            </Button>
          </div>
        </form>

        <div className="flex min-w-0 flex-col gap-4">
          {notice ? <Notice tone="success">{notice}</Notice> : null}
          {courses.isPending ? (
            <p className="text-sm text-muted">{tCommon('loading')}</p>
          ) : courses.isError ? (
            <div className="flex flex-col items-start gap-3">
              <Notice tone="error">{errorText(courses.error)}</Notice>
              <Button onClick={() => courses.refetch()}>{tCommon('retry')}</Button>
            </div>
          ) : rows.length === 0 ? (
            <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('empty')}</p>
          ) : (
            <table className="w-full table-fixed border-collapse text-sm">
              <thead>
                <tr className="h-9 text-left text-xs text-muted">
                  <th scope="col" className="font-normal">{t('name')}</th>
                  <th scope="col" className="w-[120px] text-right font-normal">{t('createdAt')}</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((course) => (
                  <tr key={course.id} className="border-t border-rule">
                    <td className="truncate py-3 pr-3 font-medium">
                      <Link href={`/admin/courses/${course.id}`} className="underline-offset-2 hover:underline">
                        {course.title}
                      </Link>
                    </td>
                    <td className="num py-3 text-right text-muted">
                      {course.createdAt ? format.dateTime(new Date(course.createdAt), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '—'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
          {courses.hasNextPage ? (
            <div className="flex items-center justify-between">
              <span className="num text-sm text-muted">{t('shown', { shown: rows.length, total })}</span>
              <Button onClick={() => courses.fetchNextPage()} pending={courses.isFetchingNextPage}>
                {t('loadMore')}
              </Button>
            </div>
          ) : null}
        </div>
      </div>
    </div>
  );
}
