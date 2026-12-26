'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import { Button, SECONDARY_BUTTON } from '@/shared/ui/Button';
import { LinkButton } from '@/shared/ui/LinkButton';
import { Notice } from '@/shared/ui/Notice';
import { PlanetArt } from '@/shared/ui/PlanetArt';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { platformUrl } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { WORLDS } from '@/shared/worlds';
import { useAdminSession } from '../AdminContext';
import { ArchivedCourse } from './ArchivedCourse';
import { CourseArchiveCard } from './CourseArchiveCard';
import { CourseCountriesLine, PublishCourseButton } from './CourseCountries';
import { CourseCustomWorld } from './CourseCustomWorld';
import { CourseDetailsForm, type CourseDetails } from './CourseDetailsForm';
import { LanguagesBar } from './LanguagesBar';
import { useAiStatus } from './ai/aiGenerate';
import { HintsAllButton } from './HintsAllButton';
import { ListeningAudioButton } from './ListeningAudioDialog';
import { InlineForm } from './InlineForm';
import { CourseVoicePanel } from './CourseVoicePanel';
import { courseStatus, useCourseEdit, useCourseTree, type CourseTree } from './courseTree';
import { ModuleCard } from './ModuleCard';
import { PublishError } from './PublishError';
import { SortableItem, SortableList } from './SortableList';

const TITLE_MAX = 200;

/**
 * Studio (plan mục 4.8, tuần 3): soạn cây Module > Bài học, kéo thả đổi thứ tự, xuất bản. Mọi thao tác ghi trả về cả
 * cây mới và thay thế cache một lần, nên màn hình luôn khớp với server dù có người khác cùng sửa.
 */
export function CourseStudioScreen({ courseId }: { courseId: string }) {
  const session = useAdminSession();
  const origin = useOrigin();
  // Khu Moov admin nằm ở trang Moov, khác host với Studio của trung tâm MOOV (null lúc render ở server: chưa hiện nút).
  const templateHref = origin ? platformUrl(origin, `/moov-admin/templates/new?fromCourse=${courseId}`) : null;
  const t = useTranslations('centerAdmin.studio');
  const tCommon = useTranslations('common');
  const tWorld = useTranslations('student.worlds');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [addingModule, setAddingModule] = useState(false);
  // Lần xuất bản đầu hỏi nơi hiện và bán (như cửa hàng ứng dụng); các lần sau đổi ở dòng "Hiện và bán ở".

  const course = useCourseTree(courseId);
  const ai = useAiStatus();
  // Thanh trên: "Khoá học & Studio / <tên khoá>" (Figma V6-02).
  useShellCrumb(course.data?.title);
  // Một mutation chung cho mọi lần sửa: mỗi lần gọi truyền vào lời gọi api trả về cây mới (`useCourseEdit`).
  const { key, run, startPublish, publishedVersion, editing, publishing, busy, error } = useCourseEdit(courseId);

  async function reorder(kind: 'modules' | 'lessons', ids: string[], parentId?: string) {
    // Huỷ lần tải lại đang chạy: nó về sau thứ tự vừa kéo sẽ đè bản cũ lên màn hình.
    await queryClient.cancelQueries({ queryKey: key });
    // Hiện thứ tự mới ngay, rồi gửi lên server.
    queryClient.setQueryData<CourseTree>(key, (tree) => {
      if (!tree) return tree;
      const byId = (list: { id?: string }[] | undefined) => new Map((list ?? []).map((item) => [item.id, item]));
      if (kind === 'modules') {
        const modules = byId(tree.modules);
        return { ...tree, modules: ids.flatMap((id) => modules.get(id) ?? []) };
      }
      return {
        ...tree,
        modules: (tree.modules ?? []).map((module) => {
          if (module.id !== parentId) return module;
          const lessons = byId(module.lessons);
          return { ...module, lessons: ids.flatMap((id) => lessons.get(id) ?? []) };
        }),
      };
    });
    const path = kind === 'modules' ? `/api/admin/courses/${courseId}/modules/order` : `/api/admin/courses/${courseId}/modules/${parentId}/lessons/order`;
    void run(() => api.put<CourseTree>(path, { ids }));
  }

  /**
   * Đưa bài tới cuối chặng đích. Hiện kết quả ngay (như đổi thứ tự) rồi gửi thứ tự mới của chặng đích, đã gồm bài này;
   * api từ chối 409 nếu danh sách đã cũ. Ô chọn khoá khi đang lưu (`pending={busy}`) nên không có lệnh chồng nhau.
   */
  async function moveLesson(lessonId: string, targetModuleId: string) {
    const target = (course.data?.modules ?? []).find((module) => module.id === targetModuleId);
    if (!target || busy) return;
    const ids = [...(target.lessons ?? []).map((lesson) => lesson.id ?? ''), lessonId];
    await queryClient.cancelQueries({ queryKey: key });
    queryClient.setQueryData<CourseTree>(key, (current) => {
      if (!current) return current;
      const moving = (current.modules ?? []).flatMap((module) => module.lessons ?? []).find((lesson) => lesson.id === lessonId);
      if (!moving) return current;
      return {
        ...current,
        modules: (current.modules ?? []).map((module) => {
          const rest = (module.lessons ?? []).filter((lesson) => lesson.id !== lessonId);
          return { ...module, lessons: module.id === targetModuleId ? [...rest, moving] : rest };
        }),
      };
    });
    void run(() => api.put<CourseTree>(`/api/admin/courses/${courseId}/lessons/${lessonId}/move`, { targetModuleId, ids }));
  }

  if (course.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (course.isError || !course.data) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{course.isError ? errorText(course.error) : t('loadFailed')}</Notice>
        <Button onClick={() => course.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }

  const tree = course.data;
  // Khoá đã lưu trữ chỉ xem được (api từ chối mọi lần sửa): màn riêng, chủ trung tâm khôi phục ở đó.
  if (tree.archivedAt) return <ArchivedCourse courseId={courseId} tree={tree} isOwner={session.role === 'OWNER'} />;
  const modules = tree.modules ?? [];
  const status = courseStatus(tree);
  const lessonCount = modules.reduce((sum, module) => sum + (module.lessons ?? []).length, 0);
  const activityCount = modules.reduce((sum, module) => sum + (module.lessons ?? []).reduce((inner, lesson) => inner + (lesson.activities ?? []).length, 0), 0);
  // Xuất bản đòi mỗi bài học có ít nhất một bài tập (api: LESSON_EMPTY): nói trước, đừng để chủ trung tâm bấm rồi mới biết.
  const emptyLessons = modules.flatMap((module) => module.lessons ?? []).filter((lesson) => (lesson.activities ?? []).length === 0);
  const publishedOn = tree.publishedAt ? format.dateTime(new Date(tree.publishedAt), { day: '2-digit', month: '2-digit', year: 'numeric' }) : null;

  function saveCourse(details: CourseDetails) {
    // Không gửi world: api giữ nguyên thế giới đã chọn (chọn thế giới là thao tác riêng, `pickWorld`).
    void run(() => api.patch<CourseTree>(`/api/admin/courses/${courseId}`, details));
  }

  /**
   * Chọn thế giới lưu ngay (một cú bấm, như Figma). Api đòi kèm tên nên gửi tên và mô tả đang có trên màn hình (cùng nguồn với mọi
   * lần sửa khác trong Studio: người khác vừa đổi tên thì lần lưu nào cũng ghi đè, kể cả lần này). Đang lưu lệnh khác thì bỏ qua
   * cú chọn, KHÔNG khoá ô chọn (khoá làm mất focus của người dùng bàn phím giữa các mũi tên).
   */
  function pickWorld(world: string) {
    if (busy) return;
    void run(() => api.patch<CourseTree>(`/api/admin/courses/${courseId}`, { title: tree.title, description: tree.description ?? '', world }));
  }

  /** Gắn thế giới riêng (hay trả về cảnh mẫu): api nhận `customWorldId` hoặc `clearCustomWorld`, và đòi tên như mọi lần PATCH. */
  function pickCustomWorld(id: string | null) {
    if (busy) return;
    const base = { title: tree.title, description: tree.description ?? '' };
    void run(() => api.patch<CourseTree>(`/api/admin/courses/${courseId}`, id ? { ...base, customWorldId: id } : { ...base, clearCustomWorld: true }));
  }

  return (
    <div>
      <Link href="/admin/courses" className="text-sm text-muted underline-offset-2 hover:underline">
        {t('back')}
      </Link>

      <div className="mt-2 flex flex-wrap items-center gap-3">
        <h1 className="min-w-[min(100%,15rem)] flex-1 text-2xl leading-8 font-semibold tracking-[-0.01em] break-words">{tree.title}</h1>
        <StatusPill tone={status === 'published' ? 'positive' : status === 'changed' ? 'warning' : 'neutral'}>
          {t(`status.${status}`, { version: tree.publishedVersion ?? 0 })}
        </StatusPill>
        {ai.data?.available ? (
          <HintsAllButton
            courseId={courseId}
            activities={modules.flatMap((module) => (module.lessons ?? []).filter((lesson) => lesson.kind !== 'EXAM').flatMap((lesson) => lesson.activities ?? []))}
            busy={busy}
            run={run}
          />
        ) : null}
        {ai.data?.available ? (
          <Link href={`/admin/courses/${courseId}/ai`} className={`inline-flex h-10 items-center justify-center gap-2 rounded-[var(--radius-control)] px-4 text-sm font-medium transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-accent ${SECONDARY_BUTTON}`}>
            {t('aiAppend')}
          </Link>
        ) : null}
        {ai.data?.available && modules.length > 0 ? (
          <Link href={`/admin/courses/${courseId}/ai-exam`} className={`inline-flex h-10 items-center justify-center gap-2 rounded-[var(--radius-control)] px-4 text-sm font-medium transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-accent ${SECONDARY_BUTTON}`}>
            {t('aiExam')}
          </Link>
        ) : null}
        {ai.data?.available && activityCount > 0 ? (
          <Link href={`/admin/courses/${courseId}/translate`} className={`inline-flex h-10 items-center justify-center gap-2 rounded-[var(--radius-control)] px-4 text-sm font-medium transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-accent ${SECONDARY_BUTTON}`}>
            {t('translateWithAi')}
          </Link>
        ) : null}
        <ListeningAudioButton courseId={courseId} tree={tree} />
        <PublishCourseButton courseId={courseId} published={tree.publishedAt != null} label={t('publish')} pending={publishing} disabled={busy || status === 'published'} onPublish={startPublish} />
      </div>
      <p className="mt-1 text-sm text-muted">
        {publishedOn
          ? t('summaryPublished', { modules: modules.length, lessons: lessonCount, date: publishedOn })
          : t('summary', { modules: modules.length, lessons: lessonCount })}
      </p>
      <p className="mt-0.5 text-sm text-muted">{t('publishHint')}</p>
      <CourseCountriesLine courseId={courseId} />
      {tree.publishedAt ? <CourseVoicePanel courseId={courseId} publishedVersion={tree.publishedVersion ?? null} isOwner={session.role === 'OWNER'} /> : null}
      <LanguagesBar courseId={courseId} tree={tree} aiAvailable={ai.data?.available === true} />

      <div className="mt-4 flex flex-col gap-4">
        {publishedVersion != null ? <Notice tone="success">{t('published', { version: publishedVersion })}</Notice> : null}
        {error ? <PublishError error={error} courseId={courseId} tree={tree} /> : null}
      </div>

      <div className="mt-4 grid items-start gap-6 lg:grid-cols-2">
        <div className="flex min-w-0 flex-col gap-4">
          <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
            <h2 className="text-base font-semibold">{t('structure')}</h2>
            <p className="text-[13px] text-muted">{t('structureHint')}</p>
          </div>
          {emptyLessons.length > 0 ? (
            <Notice tone="warning">{t('emptyLessonsBanner', { title: emptyLessons[0].title || t('untitled'), others: emptyLessons.length - 1 })}</Notice>
          ) : null}
          {modules.length === 0 ? (
            <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('modulesEmpty')}</p>
          ) : null}
          <SortableList ids={modules.map((module) => module.id ?? '')} onReorder={(ids) => reorder('modules', ids)} disabled={busy}>
            <ul className="flex flex-col gap-3">
              {modules.map((module, index) => {
                const id = module.id ?? '';
                return (
                  <SortableItem key={id} id={id} title={module.title ?? ''}>
                    {(handle) => (
                      <ModuleCard
                        courseId={courseId}
                        module={module}
                        index={index}
                        handle={handle}
                        pending={busy}
                        onRename={(title) => run(() => api.patch<CourseTree>(`/api/admin/courses/${courseId}/modules/${id}`, { title }))}
                        onDelete={() => run(() => api.del<CourseTree>(`/api/admin/courses/${courseId}/modules/${id}`))}
                        onAddLesson={(title, kind) => run(() => api.post<CourseTree>(`/api/admin/courses/${courseId}/modules/${id}/lessons`, { title, kind }))}
                        onReorderLessons={(ids) => reorder('lessons', ids, id)}
                        chapters={modules.map((chapter) => ({ id: chapter.id ?? '', title: chapter.title ?? '' }))}
                        onMoveLesson={(lessonId, targetId) => moveLesson(lessonId, targetId)}
                      />
                    )}
                  </SortableItem>
                );
              })}
            </ul>
          </SortableList>

          {addingModule ? (
            <InlineForm
              label={t('moduleTitle')}
              maxLength={TITLE_MAX}
              submitLabel={t('addModule')}
              pending={busy}
              autoFocus
              onSubmit={(title) => {
                void run(() => api.post<CourseTree>(`/api/admin/courses/${courseId}/modules`, { title }));
                setAddingModule(false);
              }}
              onCancel={() => setAddingModule(false)}
            />
          ) : (
            <div>
              <Button onClick={() => setAddingModule(true)}>{t('addModule')}</Button>
            </div>
          )}

        </div>

        <div className="flex min-w-0 flex-col gap-4">
          {/* Trung tâm MOOV (C2): thay "Đưa vào kho". Khung của khoá thành mẫu khoá học ở khu Moov admin (nhân viên Moov sửa rồi xuất bản ở đó). */}
          {session.isMoov && session.role === 'OWNER' && templateHref ? (
            <section aria-labelledby="template-title" className="flex flex-wrap items-center gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-5">
              <div className="min-w-0 flex-1">
                <h2 id="template-title" className="font-semibold">
                  {t('template.title')}
                </h2>
                <p className="mt-0.5 text-sm text-muted">{t('template.hint')}</p>
              </div>
              <a href={templateHref} className="inline-flex h-10 items-center justify-center rounded-[var(--radius-control)] bg-primary px-4 text-sm font-medium text-white hover:bg-black">
                {t('template.create')}
              </a>
            </section>
          ) : null}

          {/* div + radiogroup, không phải fieldset: legend của fieldset nằm đè lên viền thẻ, không như Figma. */}
          <div role="radiogroup" aria-labelledby="course-world-title" className="min-w-0 rounded-[var(--radius-card)] border border-border bg-surface p-5">
            <h2 id="course-world-title" className="text-base font-semibold">
              {t('courseWorld')}
            </h2>
            <p id="course-world-hint" className="mt-0.5 text-[13px] text-muted">
              {tree.world ? t('courseWorldHint') : `${t('courseWorldAuto')} ${t('courseWorldHint')}`}
            </p>
            <div className="mt-4 grid grid-cols-2 gap-4 sm:grid-cols-4">
              {WORLDS.map((world) => {
                const selected = tree.world === world.slug;
                return (
                  <label
                    key={world.slug}
                    className={`relative flex cursor-pointer flex-col overflow-hidden rounded-[10px] border-2 bg-surface has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent ${
                      selected ? 'border-primary' : 'border-transparent hover:border-control'
                    }`}
                  >
                    <input
                      type="radio"
                      name="world"
                      value={world.slug}
                      checked={selected}
                      aria-describedby="course-world-hint"
                      onChange={() => pickWorld(world.slug)}
                      className="sr-only"
                    />
                    <PlanetArt world={world} size={84} className="h-[124px]" />
                    <span className="px-1.5 py-2 text-center text-[13px] leading-tight font-semibold">{tWorld(world.slug)}</span>
                    {selected ? (
                      <span aria-hidden="true" className="absolute top-1.5 right-1.5 grid size-5 place-items-center rounded-full bg-primary text-[11px] font-bold text-white">
                        ✓
                      </span>
                    ) : null}
                  </label>
                );
              })}
            </div>
          </div>

          {session.isMoov ? null : <CourseCustomWorld baseWorld={tree.world} customWorldId={tree.customWorldId} busy={busy} onChange={pickCustomWorld} />}

          <div>
            <CourseDetailsForm key={`${tree.title}|${tree.description}|${tree.teachingLanguage}|${tree.subject}|${(tree.levels ?? []).join('|')}`} tree={tree} pending={editing} onSave={saveCourse} />
          </div>

          <div className="rounded-[var(--radius-card)] border border-border p-4">
            <p className="text-sm font-medium">{t('intro.title')}</p>
            <p className="mt-1 mb-3 text-xs text-muted">{t('intro.hint')}</p>
            <LinkButton href={`/admin/courses/${courseId}/intro`}>{t('intro.open')}</LinkButton>
          </div>

          {session.role === 'OWNER' ? (
            <CourseArchiveCard courseId={courseId} title={tree.title ?? ''} published={tree.publishedAt != null} counts={{ modules: modules.length, lessons: lessonCount, activities: activityCount }} />
          ) : null}
        </div>
      </div>
    </div>
  );
}
