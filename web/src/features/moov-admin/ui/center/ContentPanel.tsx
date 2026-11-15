'use client';

import { useInfiniteQuery, useMutation, useQueryClient, type InfiniteData, type UseInfiniteQueryResult } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useState, type FormEvent, type ReactNode } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { formatBytes } from '@/shared/formatBytes';
import { Button } from '@/shared/ui/Button';
import { BookIcon, ImageIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { centerKey } from './queries';

type CoursePage = components['schemas']['PageResponseModeratedCourse'];
type Course = components['schemas']['ModeratedCourse'];
type MediaPage = components['schemas']['PageResponseMediaView'];
type Media = components['schemas']['MediaView'];
type Tab = 'courses' | 'media';

const COURSE_PAGE = 20;
const MEDIA_PAGE = 24;

/**
 * Gỡ nội dung vì khiếu nại (B10, A5; không có frame Figma). Khoá và media của trung tâm, mỗi mục gỡ được sau một bước
 * xác nhận có lý do bắt buộc: gỡ khoá chặn mọi trung tâm và học sinh ngay, gỡ media xoá file thật (AGENTS, Lưu ý đang mở).
 */
export function ContentPanel({ centerId }: { centerId: string }) {
  const t = useTranslations('moovAdmin.center.content');
  const [tab, setTab] = useState<Tab>('courses');
  const courses = usePaged<CoursePage>([...centerKey(centerId), 'courses'], '/api/moov-admin/content/courses', centerId, COURSE_PAGE, tab === 'courses');
  const media = usePaged<MediaPage>([...centerKey(centerId), 'media'], '/api/moov-admin/content/media', centerId, MEDIA_PAGE, tab === 'media');
  const courseItems = courses.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const mediaItems = media.data?.pages.flatMap((page) => page.items ?? []) ?? [];

  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5" aria-labelledby="center-content">
      <h2 id="center-content" className="text-base font-semibold">
        {t('title')}
      </h2>
      <p className="mt-1 text-[13px] text-muted">{t('hint')}</p>
      <div role="group" aria-label={t('tabs')} className="mt-4 flex gap-1">
        {(['courses', 'media'] as const).map((value) => (
          <button
            key={value}
            type="button"
            aria-pressed={tab === value}
            onClick={() => setTab(value)}
            className={`inline-flex h-9 items-center gap-1.5 rounded-[var(--radius-control)] px-3 text-sm ${
              tab === value ? 'bg-accent-soft font-medium text-accent-ink' : 'text-muted hover:bg-raised hover:text-ink'
            }`}
          >
            {value === 'courses' ? <BookIcon /> : <ImageIcon />}
            {t(value)}
          </button>
        ))}
      </div>
      <div className="mt-4">
        {tab === 'courses' ? (
          <Paged query={courses} count={courseItems.length} empty={t('noCourses')}>
            <ul className="flex flex-col">
              {courseItems.map((course) => (
                <CourseRow key={course.id} centerId={centerId} course={course} />
              ))}
            </ul>
          </Paged>
        ) : (
          <Paged query={media} count={mediaItems.length} empty={t('noMedia')}>
            <ul className="grid gap-3 sm:grid-cols-2">
              {mediaItems.map((item) => (
                <MediaRow key={item.id} centerId={centerId} media={item} />
              ))}
            </ul>
          </Paged>
        )}
      </div>
    </section>
  );
}

type Page = { page?: number; total?: number };

function usePaged<P extends Page>(key: readonly unknown[], path: string, centerId: string, size: number, enabled: boolean) {
  return useInfiniteQuery({
    queryKey: key,
    queryFn: ({ pageParam }) => api.get<P>(path, { center: centerId, page: pageParam, size }),
    initialPageParam: 0,
    getNextPageParam: (last) => (((last.page ?? 0) + 1) * size < (last.total ?? 0) ? (last.page ?? 0) + 1 : undefined),
    enabled,
  });
}

/** Trạng thái tải, lỗi, rỗng và "Xem thêm" chung cho hai danh sách. */
function Paged({
  query,
  count,
  empty,
  children,
}: {
  query: UseInfiniteQueryResult<InfiniteData<Page>>;
  count: number;
  empty: string;
  children: ReactNode;
}) {
  const t = useTranslations('moovAdmin.center.content');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  if (query.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (query.isError) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{errorText(query.error)}</Notice>
        <Button onClick={() => query.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }
  if (count === 0) return <p className="text-sm text-muted">{empty}</p>;
  return (
    <>
      {children}
      {query.hasNextPage ? (
        <div className="mt-3 flex items-center justify-between gap-3">
          <span className="num text-sm text-muted">{t('shown', { shown: count, total: query.data.pages[0]?.total ?? 0 })}</span>
          <Button onClick={() => query.fetchNextPage()} pending={query.isFetchingNextPage}>
            {t('more')}
          </Button>
        </div>
      ) : null}
    </>
  );
}

function CourseRow({ centerId, course }: { centerId: string; course: Course }) {
  const t = useTranslations('moovAdmin.center.content');
  const format = useFormatter();
  const day = (value: string | undefined) => (value ? format.dateTime(new Date(value), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '');
  const removed = Boolean(course.removedAt);
  const meta = [
    course.publishedAt ? t('published', { date: day(course.publishedAt) }) : t('draft'),
    course.library ? t('library') : null,
    (course.centersUsing ?? 0) > 0 ? t('centersUsing', { count: course.centersUsing ?? 0 }) : null,
  ].filter(Boolean);

  return (
    <li className="border-t border-rule py-3 first:border-t-0 first:pt-0">
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0">
          <p className={`text-sm font-medium break-words ${removed ? 'text-muted line-through' : ''}`}>{course.title}</p>
          <p className="mt-0.5 text-[13px] text-muted">{meta.join(' · ')}</p>
        </div>
        {removed ? <StatusPill tone="negative">{t('removedOn', { date: day(course.removedAt) })}</StatusPill> : null}
      </div>
      {removed ? null : (
        <RemoveForm
          centerId={centerId}
          path={`/api/moov-admin/content/courses/${encodeURIComponent(course.id ?? '')}/remove`}
          name={course.title ?? ''}
          action={t('removeCourse')}
          warning={(course.centersUsing ?? 0) > 0 ? t('courseWarningShared', { count: course.centersUsing ?? 0 }) : t('courseWarning')}
          done={t('courseRemoved')}
        />
      )}
    </li>
  );
}

function MediaRow({ centerId, media }: { centerId: string; media: Media }) {
  const t = useTranslations('moovAdmin.center.content');
  const format = useFormatter();
  const size = formatBytes(format, media.sizeBytes);
  return (
    <li className="flex flex-col gap-2 rounded-[var(--radius-control)] border border-border p-3">
      {media.kind === 'IMAGE' && media.url ? (
        // URL ký sống 1 giờ, không qua image optimizer (AGENTS.md, mục Giao diện).
        // eslint-disable-next-line @next/next/no-img-element
        <img src={media.url} alt={media.originalName ?? ''} width={320} height={180} className="aspect-video w-full rounded-[6px] bg-raised object-contain" />
      ) : media.url ? (
        <audio controls preload="metadata" src={media.url} className="w-full" aria-label={media.originalName ?? ''} />
      ) : null}
      <div className="min-w-0">
        <p className="truncate text-sm font-medium">{media.originalName}</p>
        <p className="num text-[13px] text-muted">{t('mediaMeta', { size, kind: media.kind === 'IMAGE' ? t('image') : t('audio') })}</p>
      </div>
      <RemoveForm
        centerId={centerId}
        path={`/api/moov-admin/content/media/${encodeURIComponent(media.id ?? '')}/remove`}
        name={media.originalName ?? ''}
        action={t('removeMedia')}
        warning={t('mediaWarning')}
        done={t('mediaRemoved')}
      />
    </li>
  );
}

/** Nút gỡ mở ra bước xác nhận: hậu quả, lý do bắt buộc (vào nhật ký), nút "Gỡ hẳn". Không hoàn tác được trên giao diện. */
function RemoveForm({ centerId, path, name, action, warning, done }: { centerId: string; path: string; name: string; action: string; warning: string; done: string }) {
  const t = useTranslations('moovAdmin.center.content');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [open, setOpen] = useState(false);
  const remove = useMutation({
    mutationFn: (reason: string) => api.post(path, { reason }),
    onSuccess: () => {
      setOpen(false);
      void queryClient.invalidateQueries({ queryKey: centerKey(centerId) });
    },
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    remove.mutate(String(new FormData(event.currentTarget).get('reason') ?? '').trim());
  }

  if (remove.isSuccess) return <Notice tone="success">{done}</Notice>;
  if (!open) {
    return (
      <Button variant="ghost" className="self-start px-2 text-negative" onClick={() => setOpen(true)} aria-label={`${action}: ${name}`}>
        {action}
      </Button>
    );
  }
  return (
    <form onSubmit={submit} className="mt-2 flex flex-col gap-3 rounded-[var(--radius-control)] border border-pill-negative-bg bg-pill-negative-bg/40 p-3">
      <p className="text-[13px]">{warning}</p>
      <TextField label={t('reason')} name="reason" minLength={3} maxLength={500} required hint={t('reasonHint')} autoFocus />
      {remove.isError ? <Notice tone="error">{errorText(remove.error)}</Notice> : null}
      <div className="flex flex-wrap justify-end gap-2">
        <Button variant="ghost" onClick={() => setOpen(false)}>
          {t('cancel')}
        </Button>
        <Button type="submit" variant="danger" pending={remove.isPending}>
          {t('confirm')}
        </Button>
      </div>
    </form>
  );
}
