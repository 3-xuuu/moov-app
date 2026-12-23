'use client';

import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useEffect, useId, useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button, SECONDARY_BUTTON } from '@/shared/ui/Button';
import { CountryAvailability, availabilityIncomplete, type Availability } from '@/shared/ui/CountryAvailability';
import { useAdminSession } from './AdminContext';
import { useAiStatus } from './studio/ai/aiGenerate';
import { SubjectPicker } from './SubjectPicker';
import type { CourseSubject } from '@/shared/courseSubjects';
import { fold } from '@/shared/fold';
import { PlusIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { PlanetArt } from '@/shared/ui/PlanetArt';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { worldOfCourse } from '@/shared/worlds';

type CoursePage = components['schemas']['PageResponseCourseView'];
type Course = components['schemas']['CourseView'];
type CourseSize = components['schemas']['CourseSize'];

const PAGE_SIZE = 100;
export const COURSES_KEY = ['admin', 'courses'] as const;

type Status = 'library' | 'draft' | 'changed' | 'published';
type Filter = 'all' | 'own' | 'library' | 'changed' | 'archived';
const FILTERS: Filter[] = ['all', 'own', 'library', 'changed', 'archived'];

/** Trạng thái của thẻ: khoá kho chỉ xem; khoá riêng chưa xuất bản lần nào là nháp; có sửa sau lần xuất bản là "có thay đổi". */
function statusOf(course: Course): Status {
  if (course.source === 'LIBRARY') return 'library';
  if (!course.publishedAt) return 'draft';
  return course.hasUnpublishedChanges ? 'changed' : 'published';
}

function matches(filter: Filter, course: Course): boolean {
  switch (filter) {
    case 'all':
      return true;
    case 'own':
      return course.source !== 'LIBRARY';
    case 'library':
      return course.source === 'LIBRARY';
    case 'changed':
      return statusOf(course) === 'changed';
    case 'archived':
      // Mục "đã lưu trữ" có danh sách riêng (api `archived=true`): mọi dòng của nó đều khớp.
      return true;
  }
}

/**
 * Khoá học và Studio (Figma V6-01): lưới thẻ khoá (riêng và từ Kho Moov) với thế giới, trạng thái xuất bản, số chặng, bài, bài tập
 * và số học sinh; lọc theo tab và tìm theo tên. Khác Figma: chưa có "Tạo bằng AI" (GĐ2) và dòng "ai sửa lúc nào" (api chưa ghi
 * người sửa). Tab và ô tìm lọc ngay trên danh sách đã tải (tối đa 100 khoá mỗi lần, "Xem thêm" cho phần còn lại).
 */
export function CoursesScreen() {
  const t = useTranslations('centerAdmin.courses');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [notice, setNotice] = useState<string | null>(null);
  const [created, setCreated] = useState(0);
  const locale = useLocale();
  // Môn và ngôn ngữ dạy của khoá mới: giáo viên chọn ngay lúc tạo (môn quyết định dạng bài gợi ý và dạng AI sinh). Ngôn ngữ mặc định theo ngôn ngữ giao diện.
  const [subject, setSubject] = useState<CourseSubject>('GENERAL');
  const [language, setLanguage] = useState<'en' | 'vi'>(locale === 'vi' ? 'vi' : 'en');
  // null: tự theo dữ liệu (chưa có khoá nào thì mở form); true/false: người dùng đã bấm nút.
  const [creating, setCreating] = useState<boolean | null>(null);
  const [filter, setFilter] = useState<Filter>('all');
  const [search, setSearch] = useState('');
  const searchId = useId();
  const ai = useAiStatus();
  const session = useAdminSession();
  const isOwner = session.role === 'OWNER';
  // Nước bán của khoá mới: sẵn nước của trung tâm (trung tâm MOOV: mọi nước), giáo viên đổi trước khi tạo.
  const defaultCountries: Availability =
    session.isMoov || !session.country ? { all: true, countries: [] } : { all: false, countries: [session.country] };
  const [countries, setCountries] = useState<Availability>(defaultCountries);

  const courses = useInfiniteQuery({
    // Khoá con của COURSES_KEY: tạo khoá, thêm khoá từ kho làm mới cả hai bản (form chọn khoá dùng khoá con `select`).
    queryKey: [...COURSES_KEY, 'studio'],
    queryFn: ({ pageParam }) =>
      api.get<CoursePage>('/api/admin/courses', { page: pageParam, size: PAGE_SIZE, includeLibrary: true, details: true }),
    initialPageParam: 0,
    getNextPageParam: (last) => (((last.page ?? 0) + 1) * PAGE_SIZE < (last.total ?? 0) ? (last.page ?? 0) + 1 : undefined),
  });
  // Tab, số đếm và ô tìm lọc trên danh sách đã tải: tải nốt mọi trang (100 khoá mỗi trang) để chúng không đếm hay báo "không khớp" sai.
  const { hasNextPage, isFetchingNextPage, fetchNextPage } = courses;
  useEffect(() => {
    if (hasNextPage && !isFetchingNextPage) void fetchNextPage();
  }, [hasNextPage, isFetchingNextPage, fetchNextPage]);
  // Khoá đã lưu trữ (V85): danh sách riêng, một trang đủ (100 khoá); khôi phục và lưu trữ làm mới nó cùng danh sách chính (khoá con của COURSES_KEY).
  const archivedList = useQuery({
    queryKey: [...COURSES_KEY, 'archived'],
    queryFn: () => api.get<CoursePage>('/api/admin/courses', { size: PAGE_SIZE, details: true, archived: true }),
  });
  const archivedRows: Course[] = archivedList.data?.items ?? [];
  const restore = useMutation({
    mutationFn: (course: Course) => api.post<void>(`/api/admin/courses/${course.id}/restore`),
    onSuccess: (_, course) => {
      setNotice(t('restored', { title: course.title ?? '' }));
      void queryClient.invalidateQueries({ queryKey: COURSES_KEY });
      void queryClient.invalidateQueries({ queryKey: ['admin', 'course', course.id] });
    },
  });
  const sizes = useQuery({
    queryKey: ['admin', 'reports', 'courses'],
    queryFn: () => api.get<CourseSize[]>('/api/admin/reports/courses'),
  });
  // Chưa có số (đang tải hoặc lỗi) thì thẻ không nói gì về học sinh, thay vì nói sai "chưa có học sinh".
  const students = sizes.data ? new Map(sizes.data.map((size) => [size.courseId, size.students ?? 0])) : null;

  const rows: Course[] = courses.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const total = courses.data?.pages[0]?.total ?? 0;
  const counts = Object.fromEntries(FILTERS.map((f) => [f, f === 'archived' ? archivedRows.length : rows.filter((course) => matches(f, course)).length])) as Record<Filter, number>;
  const needle = fold(search.trim());
  const archivedTab = filter === 'archived';
  const shown = (archivedTab ? archivedRows : rows).filter((course) => matches(filter, course) && (needle === '' || fold(course.title ?? '').includes(needle)));
  const showForm = creating ?? (courses.isSuccess && total === 0);

  const create = useMutation({
    mutationFn: (input: components['schemas']['CreateCourseRequest']) => api.post<Course>('/api/admin/courses', input),
    onSuccess: (course) => {
      setNotice(t('created', { title: course.title ?? '' }));
      // Dựng lại form để xoá ô đã nhập.
      setCreated((n) => n + 1);
      setCountries(defaultCountries);
      setCreating(false);
      void queryClient.invalidateQueries({ queryKey: COURSES_KEY });
    },
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setNotice(null);
    create.mutate({ title: String(new FormData(event.currentTarget).get('title')).trim(), subject, teachingLanguage: language, countries });
  }

  return (
    <div>
      <div className="flex flex-wrap items-end justify-between gap-x-4 gap-y-3">
        <div className="min-w-0">
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
          <p className="mt-1 text-sm text-muted">{t('subtitle')}</p>
        </div>
        <div className="flex flex-wrap items-center gap-3">
          {ai.data?.available ? (
            <Link href="/admin/ai" className={`inline-flex h-10 items-center justify-center gap-2 rounded-[var(--radius-control)] px-4 text-sm font-medium transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-accent ${SECONDARY_BUTTON}`}>
              {t('createWithAi')}
            </Link>
          ) : null}
          {ai.data?.available ? (
            <Link href="/admin/courses/new/ai" className={`inline-flex h-10 items-center justify-center gap-2 rounded-[var(--radius-control)] px-4 text-sm font-medium transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-accent ${SECONDARY_BUTTON}`}>
              {t('createCourseWithAi')}
            </Link>
          ) : null}
          <Button variant="primary" aria-expanded={showForm} onClick={() => setCreating(!showForm)}>
            <PlusIcon />
            {t('create')}
          </Button>
        </div>
      </div>

      {showForm ? (
        <form key={created} onSubmit={submit} className="mt-5 max-w-[560px] rounded-[var(--radius-card)] border border-border bg-surface p-5">
          <h2 className="text-base font-semibold">{t('formTitle')}</h2>
          <p className="mt-1 text-sm text-muted">{t('formHint')}</p>
          {create.isError ? (
            <div className="mt-4">
              <Notice tone="error">{errorText(create.error)}</Notice>
            </div>
          ) : null}
          <TextField className="mt-4" label={t('titleLabel')} name="title" maxLength={200} required autoComplete="off" />
          <div className="mt-4">
            <SubjectPicker value={subject} onChange={setSubject} />
          </div>
          <fieldset className="mt-4 min-w-0">
            <legend className="mb-2 text-sm font-medium">{t('language')}</legend>
            <div className="inline-flex gap-0.5 rounded-[9px] bg-raised p-[3px]">
              {(['en', 'vi'] as const).map((code) => (
                <label
                  key={code}
                  className={`inline-flex h-10 cursor-pointer items-center rounded-[7px] px-4 text-sm font-semibold has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-accent ${
                    language === code ? 'bg-surface text-ink shadow-sm' : 'text-muted hover:text-ink'
                  }`}
                >
                  <input type="radio" name="teachingLanguage" value={code} checked={language === code} onChange={() => setLanguage(code)} className="sr-only" />
                  {t(`languages.${code}`)}
                </label>
              ))}
            </div>
          </fieldset>
          <div className="mt-4">
            <CountryAvailability value={countries} onChange={setCountries} />
          </div>
          <div className="mt-4 flex justify-end">
            <Button type="submit" variant="primary" pending={create.isPending} disabled={availabilityIncomplete(countries)}>
              {t('add')}
            </Button>
          </div>
        </form>
      ) : null}

      {notice ? (
        <div className="mt-5">
          <Notice tone="success">{notice}</Notice>
        </div>
      ) : null}

      <div className="mt-6 flex flex-wrap items-end gap-x-6 gap-y-3 border-b border-rule">
        <div role="group" aria-label={t('filters.label')} className="flex min-w-0 flex-1 gap-5 overflow-x-auto">
          {FILTERS.map((f) => (
            <button
              key={f}
              type="button"
              aria-pressed={filter === f}
              onClick={() => setFilter(f)}
              className={`-mb-px inline-flex h-11 items-center gap-1.5 border-b-2 text-sm font-semibold whitespace-nowrap focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                filter === f ? 'border-primary text-ink' : 'border-transparent text-muted hover:text-ink'
              }`}
            >
              {t(`filters.${f}`)}
              <span className="num text-[13px] font-semibold text-muted">{(f === 'archived' ? archivedList.isSuccess : courses.isSuccess) ? counts[f] : ''}</span>
            </button>
          ))}
        </div>
        <div className="mb-2 w-full sm:w-[260px]">
          <label htmlFor={searchId} className="sr-only">
            {t('search')}
          </label>
          <input
            id={searchId}
            type="search"
            value={search}
            onChange={(event) => setSearch(event.target.value)}
            placeholder={t('search')}
            className="h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base placeholder:text-muted focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent sm:text-sm"
          />
        </div>
      </div>

      <div className="mt-5">
        {archivedTab ? (
          <>
            <p className="mb-4 text-sm text-muted">{t('archivedHint')}</p>
            {restore.isError ? (
              <div className="mb-4">
                <Notice tone="error">{errorText(restore.error)}</Notice>
              </div>
            ) : null}
            {archivedList.isPending ? (
              <p className="text-sm text-muted">{tCommon('loading')}</p>
            ) : archivedList.isError ? (
              <div className="flex flex-col items-start gap-3">
                <Notice tone="error">{errorText(archivedList.error)}</Notice>
                <Button onClick={() => archivedList.refetch()}>{tCommon('retry')}</Button>
              </div>
            ) : archivedRows.length === 0 ? (
              <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('archivedEmpty')}</p>
            ) : shown.length === 0 ? (
              <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('noMatch')}</p>
            ) : (
              <ul className="grid grid-cols-1 gap-5 sm:grid-cols-2 xl:grid-cols-3">
                {shown.map((course) => (
                  <CourseCard
                    key={course.id}
                    course={course}
                    students={students ? (students.get(course.id) ?? 0) : null}
                    onRestore={isOwner ? () => restore.mutate(course) : undefined}
                    restoring={restore.isPending && restore.variables?.id === course.id}
                  />
                ))}
              </ul>
            )}
          </>
        ) : courses.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : courses.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(courses.error)}</Notice>
            <Button onClick={() => courses.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : rows.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('empty')}</p>
        ) : shown.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('noMatch')}</p>
        ) : (
          <ul className="grid grid-cols-1 gap-5 sm:grid-cols-2 xl:grid-cols-3">
            {shown.map((course) => (
              <CourseCard key={`${course.source}:${course.id}`} course={course} students={students ? (students.get(course.id) ?? 0) : null} />
            ))}
          </ul>
        )}
      </div>
    </div>
  );
}

/** `onRestore`: khoá đã lưu trữ (mục "Đã lưu trữ"): nút Khôi phục (chỉ chủ trung tâm, nên vắng với giáo viên) nằm trên lớp liên kết kéo giãn của thẻ. */
function CourseCard({ course, students, onRestore, restoring = false }: { course: Course; students: number | null; onRestore?: () => void; restoring?: boolean }) {
  const t = useTranslations('centerAdmin.courses');
  const tWorld = useTranslations('student.worlds');
  const format = useFormatter();
  const archived = course.archivedAt != null;
  const status = statusOf(course);
  const world = worldOfCourse(course.id ?? '', course.world);
  const date = (iso: string | undefined) => (iso ? format.dateTime(new Date(iso), { day: '2-digit', month: '2-digit' }) : '');
  // Khoá riêng mở ở Studio; khoá kho không mở được cây nháp, chỉ xem trước ở Kho Moov.
  const href = course.source === 'LIBRARY' ? `/admin/library/${course.id}` : `/admin/courses/${course.id}`;

  return (
    <li className="relative flex flex-col overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface">
      <PlanetArt world={world} size={120} className="h-[150px]">
        <span className="absolute bottom-2.5 left-3 rounded-[5px] bg-[rgba(11,22,52,0.6)] px-2 py-1 text-[11px] leading-none font-bold text-white">
          {tWorld(world.slug)}
        </span>
      </PlanetArt>
      <div className="flex flex-1 flex-col p-4">
        <div className="flex items-center justify-between gap-2">
          <span className="text-[11px] font-semibold tracking-[0.05em] text-muted uppercase">{t(status === 'library' ? 'sourceLibrary' : 'sourceOwn')}</span>
          {archived ? (
            <StatusPill tone="neutral">{t('filters.archived')}</StatusPill>
          ) : status === 'library' ? (
            <StatusPill tone="accent">{t('status.library')}</StatusPill>
          ) : status === 'draft' ? (
            <StatusPill tone="neutral">{t('status.draft')}</StatusPill>
          ) : status === 'changed' ? (
            <StatusPill tone="warning">{t('status.changed')}</StatusPill>
          ) : (
            <StatusPill tone="positive">{t('status.published')}</StatusPill>
          )}
        </div>
        <h2 className="mt-2 text-[17px] leading-snug font-bold">
          {/* Cả thẻ bấm được: liên kết kéo giãn phủ kín thẻ (bấm đâu cũng mở), tên khoá là chữ của liên kết. */}
          <Link href={href} className="after:absolute after:inset-0 after:content-[''] hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent">
            {course.title}
          </Link>
        </h2>
        <p className="num mt-0.5 text-[13px] text-muted">
          {t('counts', { modules: course.modules ?? 0, lessons: course.lessons ?? 0, activities: course.activities ?? 0 })}
        </p>
        <div className="mt-auto flex items-center justify-between gap-3 border-t border-rule pt-3 text-xs font-medium text-muted">
          <span className="num">{students === null ? '' : students > 0 ? t('students', { count: students }) : t('noStudents')}</span>
          <span className="num">
            {archived
              ? t('archivedOn', { date: date(course.archivedAt) })
              : status === 'library'
              ? course.publishedAt
                ? t('moovUpdated', { date: date(course.publishedAt) })
                : ''
              : course.publishedAt
                ? t('publishedOn', { date: date(course.publishedAt) })
                : t('createdOn', { date: date(course.createdAt) })}
          </span>
        </div>
        {onRestore ? (
          <Button className="relative z-10 mt-3 self-start" aria-label={t('restoreLabel', { title: course.title ?? '' })} pending={restoring} onClick={onRestore}>
            {t('restore')}
          </Button>
        ) : null}
      </div>
    </li>
  );
}
