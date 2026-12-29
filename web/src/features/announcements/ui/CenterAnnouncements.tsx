'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useEffect, useId, useRef, useState, type FormEvent } from 'react';
import { useAdminSession } from '@/features/center-admin/ui/AdminContext';
import { COURSES_KEY } from '@/features/center-admin/ui/CoursesScreen';
import { ANNOUNCEMENT_ICON, NotificationContent, notificationBox } from '@/features/student/ui/hub/NotificationBox';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useLeaveGuard } from '@/shared/useLeaveGuard';
import { useSend, type CenterAnnouncement, type CenterDraft } from '../api';
import { BODY_LIMITS, TITLE_LIMITS, cleanText, textLength, textProblem } from '../text';
import { CountedField } from './CountedField';
import { SendDialog } from './SendDialog';
import { SentList } from './SentList';

type Audience = 'CENTER_STUDENTS' | 'COURSE_STUDENTS';
type Field = 'audience' | 'course' | 'title' | 'body';
type CoursePage = components['schemas']['PageResponseCourseView'];

/** Mọi khoá trung tâm dạy được, kể cả khoá kho Moov đã thêm (trang 100 của api, đọc hết). */
function useCourses() {
  return useQuery({
    queryKey: [...COURSES_KEY, 'announce'],
    queryFn: async () => {
      const all: NonNullable<CoursePage['items']> = [];
      for (let page = 0; ; page++) {
        const data = await api.get<CoursePage>('/api/admin/courses', { page, size: 100, includeLibrary: true });
        all.push(...(data.items ?? []));
        if (!data.items?.length || all.length >= (data.total ?? 0)) return all;
      }
    },
  });
}

/**
 * Trung tâm soạn thông báo cho học sinh (Nhóm 17, N4). Chủ trung tâm gửi cả trung tâm hay một khoá, giáo viên chỉ một khoá. Người gửi thấy
 * đúng khung em sẽ thấy, và trước khi gửi thấy đúng số em sẽ nhận.
 *
 * @param appName tên app của trung tâm, là người gửi em nhìn thấy
 */
export function CenterAnnouncements({ appName }: { appName: string | null }) {
  const t = useTranslations('centerAdmin.announcements');
  const tStudent = useTranslations('student.notifications');
  const tError = useTranslations('errors');
  const errorText = useErrorMessage();
  const session = useAdminSession();
  const owner = session.role === 'OWNER';
  // Chủ trung tâm phải tự chọn: không mặc định gửi cả trung tâm.
  const [audience, setAudience] = useState<Audience | ''>(owner ? '' : 'COURSE_STUDENTS');
  const [courseId, setCourseId] = useState('');
  const [title, setTitle] = useState('');
  const [body, setBody] = useState('');
  const [errors, setErrors] = useState<Partial<Record<Field, string>>>({});
  const [focus, setFocus] = useState<{ field: Field } | null>(null);
  const [confirming, setConfirming] = useState<CenterDraft | null>(null);
  const [result, setResult] = useState<'sent' | 'dead' | null>(null);
  const [page, setPage] = useState(0);
  const courses = useCourses();
  const send = useSend<CenterDraft, CenterAnnouncement>('center');
  const courseSelectId = useId();
  const audienceRef = useRef<HTMLInputElement>(null);
  const courseRef = useRef<HTMLSelectElement>(null);
  const titleRef = useRef<HTMLInputElement & HTMLTextAreaElement>(null);
  const bodyRef = useRef<HTMLInputElement & HTMLTextAreaElement>(null);
  const dirty = title.trim() !== '' || body.trim() !== '';
  useLeaveGuard(true, t('leaveWarning'), () => undefined, () => dirty);

  useEffect(() => {
    if (focus) ({ audience: audienceRef, course: courseRef, title: titleRef, body: bodyRef })[focus.field].current?.focus();
  }, [focus]);

  function edit<T>(field: Field, set: (value: T) => void) {
    return (value: T) => {
      set(value);
      setResult(null);
      setErrors((current) => ({ ...current, [field]: undefined }));
    };
  }

  function show(found: Partial<Record<Field, string>>) {
    setErrors(found);
    const first = (['audience', 'course', 'title', 'body'] as const).find((field) => found[field]);
    if (first) setFocus({ field: first });
    return first !== undefined;
  }

  function problem(value: string, limits: { min: number; max: number }): string | undefined {
    const kind = textProblem(value, limits);
    return kind ? t(`fieldError.${kind}`, { ...limits, over: textLength(value) - limits.max }) : undefined;
  }

  function review(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setResult(null);
    const invalid = show({
      audience: audience ? undefined : t('fieldError.audience'),
      course: audience === 'COURSE_STUDENTS' && !courseId ? t('fieldError.course') : undefined,
      title: problem(title, TITLE_LIMITS),
      body: problem(body, BODY_LIMITS),
    });
    if (invalid || !audience) return;
    send.reset();
    setConfirming({ audience, courseId: audience === 'COURSE_STUDENTS' ? courseId : undefined, title: cleanText(title), body: cleanText(body) });
  }

  function confirm() {
    if (!confirming) return;
    send.mutate(confirming, {
      onSuccess: (view) => {
        setConfirming(null);
        setPage(0);
        // Gửi lặp mà bản cũ đã thu hồi hay gửi không xong: chưa có gì được gửi thêm, giữ chữ để người dùng quyết định.
        if (view.status === 'WITHDRAWN' || view.status === 'FAILED') {
          setResult('dead');
          return;
        }
        setResult('sent');
        setAudience(owner ? '' : 'COURSE_STUDENTS');
        setCourseId('');
        setTitle('');
        setBody('');
      },
      onError: (error) => {
        const field: Field | null = isApiError(error, 'ANNOUNCEMENT_TITLE_INVALID')
          ? 'title'
          : isApiError(error, 'ANNOUNCEMENT_BODY_INVALID')
            ? 'body'
            : isApiError(error, 'ANNOUNCEMENT_AUDIENCE_INVALID')
              ? confirming.courseId
                ? 'course'
                : 'audience'
              : null;
        if (!field) return;
        setConfirming(null);
        show({ [field]: errorText(error) });
      },
    });
  }

  // Trung tâm MOOV không có học sinh (api 404).
  if (session.isMoov) return <Notice>{tError('CENTER_NOT_FOUND')}</Notice>;

  const course = courses.data?.find((item) => item.id === confirming?.courseId)?.title ?? t('unknownCourse');
  const radio = 'flex min-h-11 cursor-pointer items-center gap-3 text-[15px]';

  return (
    <div className="flex w-full max-w-[1040px] flex-col gap-6">
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>

      <div className="grid grid-cols-1 gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,360px)] lg:items-start">
        <form noValidate onSubmit={review} aria-labelledby="compose-title" className="flex flex-col gap-4 rounded-[var(--radius-card)] border border-border bg-surface p-4">
          <h2 id="compose-title" className="text-lg font-semibold">
            {t('composeTitle')}
          </h2>
          {owner ? (
            <fieldset aria-describedby={errors.audience ? 'audience-error' : undefined}>
              <legend className="mb-1 text-sm font-medium">{t('audienceLabel')}</legend>
              <div className="flex flex-wrap gap-x-6">
                {(['CENTER_STUDENTS', 'COURSE_STUDENTS'] as const).map((value) => (
                  <label key={value} className={radio}>
                    <input
                      ref={value === 'CENTER_STUDENTS' ? audienceRef : undefined}
                      type="radio"
                      name="audience"
                      checked={audience === value}
                      onChange={() => edit('audience', setAudience)(value)}
                      className="size-5 accent-[var(--primary)]"
                    />
                    {t(`audience.${value}`)}
                  </label>
                ))}
              </div>
              {errors.audience ? (
                <p id="audience-error" role="alert" className="text-sm text-negative">
                  {errors.audience}
                </p>
              ) : null}
            </fieldset>
          ) : null}
          {audience === 'COURSE_STUDENTS' ? (
            <div>
              <label htmlFor={courseSelectId} className="mb-2 block text-sm font-medium">
                {t('course')}
              </label>
              <select
                id={courseSelectId}
                ref={courseRef}
                value={courseId}
                onChange={(event) => edit('course', setCourseId)(event.target.value)}
                aria-invalid={errors.course ? true : undefined}
                aria-describedby={errors.course ? `${courseSelectId}-error` : undefined}
                className="block h-11 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base aria-invalid:border-negative"
              >
                <option value="">{courses.isPending ? t('coursesLoading') : t('chooseCourse')}</option>
                {courses.data?.map((item) => (
                  <option key={item.id} value={item.id}>
                    {item.title}
                  </option>
                ))}
              </select>
              {errors.course ? (
                <p id={`${courseSelectId}-error`} role="alert" className="mt-1 text-sm text-negative">
                  {errors.course}
                </p>
              ) : null}
              {courses.isError ? <LoadError error={courses.error} onRetry={() => void courses.refetch()} className="mt-2" /> : null}
              {courses.data?.length === 0 ? <p className="mt-1 text-sm text-muted">{t('noCourses')}</p> : null}
            </div>
          ) : null}
          <CountedField area="center" label={t('titleLabel')} value={title} onChange={edit('title', setTitle)} max={TITLE_LIMITS.max} hint={t('titleHint', TITLE_LIMITS)} error={errors.title} inputRef={titleRef} />
          <CountedField area="center" label={t('bodyLabel')} value={body} onChange={edit('body', setBody)} max={BODY_LIMITS.max} hint={t('bodyHint', BODY_LIMITS)} error={errors.body} multiline inputRef={bodyRef} />
          {result === 'sent' ? <Notice tone="success">{t('sent')}</Notice> : null}
          {result === 'dead' ? <Notice tone="warning">{t('dead')}</Notice> : null}
          <Button type="submit" variant="primary" className="min-h-11 self-start">
            {t('send')}
          </Button>
        </form>

        <section aria-labelledby="preview-title" className="flex flex-col gap-2 rounded-[var(--radius-card)] border border-border bg-surface p-4">
          <h2 id="preview-title" className="text-lg font-semibold">
            {t('previewTitle')}
          </h2>
          <div className={`${notificationBox(false)} font-body`}>
            <NotificationContent
              icon={ANNOUNCEMENT_ICON}
              from={tStudent('kind.ANNOUNCEMENT.from', { center: appName ?? session.name })}
              title={cleanText(title) || t('previewNoTitle')}
              body={cleanText(body) || t('previewNoBody')}
              unreadLabel={tStudent('unread')}
            >
              <span className="mt-0.5 block text-xs text-site-muted">{tStudent('justNow')}</span>
            </NotificationContent>
          </div>
        </section>
      </div>

      <SentList<CenterAnnouncement> area="center" page={page} onPage={setPage} canWithdraw={(item) => item.canWithdraw === true}>
        {(item) => (
          <>
            <p className="text-sm font-medium text-accent-ink">
              {item.audience === 'COURSE_STUDENTS' ? t('toCourse', { course: item.courseTitle ?? t('unknownCourse') }) : t('audience.CENTER_STUDENTS')}
            </p>
            <div>
              <p className="font-semibold">{item.title}</p>
              <p className="mt-0.5 text-sm whitespace-pre-line text-muted">{item.body}</p>
            </div>
          </>
        )}
      </SentList>

      {confirming ? (
        <SendDialog
          area="center"
          audience={{ audience: confirming.audience, courseId: confirming.courseId }}
          confirmLabel={(n) => t('dialog.confirmCount', { n })}
          describe={(n) =>
            confirming.courseId ? <p className="font-semibold">{t('dialog.course', { course, n })}</p> : <p className="font-semibold">{t('dialog.center', { n })}</p>
          }
          empty={confirming.courseId ? t('dialog.emptyCourse', { course }) : t('dialog.emptyCenter')}
          pending={send.isPending}
          error={send.error}
          onConfirm={confirm}
          onCancel={() => setConfirming(null)}
        >
          <p className="font-semibold">{confirming.title}</p>
          <p className="mt-1 text-sm whitespace-pre-line">{confirming.body}</p>
        </SendDialog>
      ) : null}
    </div>
  );
}
