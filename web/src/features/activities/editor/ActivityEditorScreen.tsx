'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useId, useState, type FormEvent } from 'react';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { SECTION_MAX, courseKey, examHref, findLesson, sectionNames, useCourseTree } from '@/features/center-admin/ui/studio/courseTree';
import { ContentEditor } from '../content/Editor';
import { DialogueEditor } from '../dialogue/Editor';
import { FillBlankEditor } from '../fill-blank/Editor';
import { FlashcardEditor } from '../flashcard/Editor';
import { MatchEditor } from '../match/Editor';
import { McqEditor } from '../mcq/Editor';
import { NumericEditor } from '../numeric/Editor';
import { OrderEditor } from '../order/Editor';
import { isRecord } from '../types';
import { WritingEditor } from '../writing/Editor';
import { TextInput } from './fields';
import {
  blankContent,
  dialogueProblem,
  hasInvalidGraph,
  isActivityType,
  isGraded,
  maxWordsValid,
  parseContent,
  parseDecimal,
  serialize,
  typesFor,
  type ActivityType,
  type EContent,
} from './model';

type CourseTree = components['schemas']['CourseTree'];

/** Bài tập đang sửa, đọc từ `GET /api/admin/courses/{id}/activities/{id}` (bản CÓ ĐÁP ÁN, chỉ Studio). */
type Loaded = { type: ActivityType; lessonId: string; title: string; points: number | null; section: string; content: EContent };

function parseLoaded(raw: unknown): Loaded | null {
  if (!isRecord(raw) || !isActivityType(raw.type) || typeof raw.title !== 'string' || typeof raw.lessonId !== 'string') return null;
  const content = parseContent(raw.type, raw.content);
  return content
    ? { type: raw.type, lessonId: raw.lessonId, title: raw.title, points: typeof raw.points === 'number' ? raw.points : null, section: typeof raw.section === 'string' ? raw.section : '', content }
    : null;
}

type Props = { courseId: string } & ({ mode: 'edit'; activityId: string } | { mode: 'new'; lessonId: string; type: string; section: string });

/**
 * Soạn một bài tập (plan mục 4.8, tuần 4): tên, điểm và nội dung theo loại. Lưu xong quay về Studio. Api kiểm tra lại toàn bộ nội
 * dung (`ActivityCodec`): lỗi `ACTIVITY_INVALID` mang câu nói rõ chỗ sai (ví dụ "chỗ trống {{2}} chưa có đáp án") và hiện nguyên văn.
 * Loại bài không đổi được sau khi tạo (xoá rồi tạo lại).
 */
export function ActivityEditorScreen(props: Props) {
  const t = useTranslations('centerAdmin.activityEditor');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const isEdit = props.mode === 'edit';
  const activityId = props.mode === 'edit' ? props.activityId : '';
  // Cây nháp (chung cache với Studio): biết bài học là đề thi hay không, và các phần đã có của đề.
  const tree = useCourseTree(props.courseId);

  const loaded = useQuery({
    queryKey: ['admin', 'activity', props.courseId, activityId],
    queryFn: async () => parseLoaded(await api.get<unknown>(`/api/admin/courses/${props.courseId}/activities/${activityId}`)),
    enabled: isEdit,
    // Bản nháp đang sửa không được bị tải lại đè lên (đổi tab, mạng chập chờn): không tải lại khi form còn mở. Nhưng gcTime 0: đóng
    // form là bỏ cache, lần mở sau luôn lấy bản mới. Giữ cache thì người thứ hai mở lại bài trong vài phút sẽ sửa trên bản cũ và
    // ghi đè thay đổi của người thứ nhất (PUT thay toàn bộ nội dung, không có kiểm tra phiên bản).
    staleTime: Infinity,
    gcTime: 0,
    refetchOnWindowFocus: false,
  });

  const lessonId = props.mode === 'new' ? props.lessonId : (loaded.data?.lessonId ?? '');
  const found = findLesson(tree.data, lessonId);
  const exam = found?.lesson.kind === 'EXAM';
  // Bài trong đề thi quay về màn soạn đề, mở đúng phần đang soạn; bài thường về Studio.
  const startSection = props.mode === 'new' ? props.section : (loaded.data?.section ?? '');
  const backHref = exam ? examHref(props.courseId, lessonId, startSection) : `/admin/courses/${props.courseId}`;
  const back = <Link href={backHref} className="text-sm text-muted underline-offset-2 hover:underline">{exam ? t('backToExam') : t('back')}</Link>;
  const failed = (message: string, retry?: () => void) => (
    <div className="flex flex-col items-start gap-3">
      {back}
      <Notice tone="error">{message}</Notice>
      {retry ? <Button onClick={retry}>{tCommon('retry')}</Button> : null}
    </div>
  );

  // Cây chỉ chặn màn hình ở lần tải đầu: lần tải lại nền (đổi tab, có mạng lại) bị lỗi vẫn giữ dữ liệu cũ, không tháo form đang
  // soạn dở. Bài đang sửa không bao giờ tải lại (`staleTime: Infinity`).
  if (!tree.data) return tree.isError ? failed(errorText(tree.error), () => void tree.refetch()) : <p className="text-sm text-muted">…</p>;
  if (isEdit && loaded.isPending) return <p className="text-sm text-muted">…</p>;
  if (loaded.isError) return failed(errorText(loaded.error));
  const data = loaded.data;
  if (isEdit && !data) return failed(t('unreadable'));
  if (!found) return failed(t('lessonNotFound'));
  const lesson: LessonInfo = { courseId: props.courseId, id: lessonId, exam, backHref, sections: sectionNames(found.lesson.activities ?? []) };

  if (props.mode === 'new') {
    if (!isActivityType(props.type)) return failed(t('unknownType'));
    // Bài viết chỉ có trong đề thi (api cũng từ chối): báo trước khi giáo viên soạn mất công.
    if (!typesFor(exam).includes(props.type)) return failed(t('writingExamOnly'));
    return <div className="max-w-[880px]">{back}<EditorForm courseId={props.courseId} target={{ mode: 'new', lessonId }} lesson={lesson} type={props.type} initial={null} initialSection={props.section} /></div>;
  }
  // `data` đã chắc có ở chế độ sửa (kiểm tra ở trên); điều kiện này chỉ để TypeScript thu hẹp kiểu.
  return data ? <div className="max-w-[880px]">{back}<EditorForm courseId={props.courseId} target={{ mode: 'edit', activityId: props.activityId }} lesson={lesson} type={data.type} initial={data} initialSection={data.section} /></div> : null;
}

type Target = { mode: 'new'; lessonId: string } | { mode: 'edit'; activityId: string };
type LessonInfo = { courseId: string; id: string; exam: boolean; backHref: string; sections: string[] };

// `initial` null = bài mới: nội dung trống dựng trong `useState` lười, không phải lúc render (blankContent sinh uuid; AGENTS.md cấm
// đọc giá trị ngẫu nhiên lúc render).
function EditorForm({ courseId, target, lesson, type, initial, initialSection }: { courseId: string; target: Target; lesson: LessonInfo; type: ActivityType; initial: Loaded | null; initialSection: string }) {
  const t = useTranslations('centerAdmin.activityEditor');
  const tType = useTranslations('centerAdmin.activityType');
  const errorText = useErrorMessage();
  const router = useRouter();
  const queryClient = useQueryClient();
  const [title, setTitle] = useState(initial?.title ?? '');
  const [points, setPoints] = useState(initial?.points == null ? '' : String(initial.points));
  const [content, setContent] = useState<EContent>(() => initial?.content ?? blankContent(type));
  const [section, setSection] = useState(initialSection);
  const [localError, setLocalError] = useState<string | null>(null);
  const sectionsId = useId();

  const save = useMutation({
    mutationFn: (body: { type: ActivityType; title: string; points: number | undefined; section: string | undefined; content: Record<string, unknown> }) =>
      target.mode === 'new'
        ? api.post<CourseTree>(`/api/admin/courses/${courseId}/lessons/${target.lessonId}/activities`, body)
        : api.put<CourseTree>(`/api/admin/courses/${courseId}/activities/${target.activityId}`, body),
    onSuccess: (tree, body) => {
      queryClient.setQueryData(courseKey(courseId), tree);
      void queryClient.invalidateQueries({ queryKey: ['admin', 'activity', courseId] });
      // Về đúng phần vừa lưu câu vào (có thể vừa đổi phần).
      router.push(lesson.exam ? examHref(lesson.courseId, lesson.id, body.section ?? '') : lesson.backHref);
    },
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setLocalError(null);
    const trimmed = title.trim();
    if (!trimmed) return setLocalError(t('titleRequired'));
    const pointsValue = points.trim() === '' ? undefined : Number(points);
    if (pointsValue !== undefined && (!Number.isInteger(pointsValue) || pointsValue < 0 || pointsValue > 1000)) return setLocalError(t('pointsInvalid'));
    if (content.type === 'NUMERIC' && (parseDecimal(content.answer) === null || (parseDecimal(content.tolerance) ?? -1) < 0)) return setLocalError(t('numericInvalid'));
    if (hasInvalidGraph(content)) return setLocalError(t('graphInvalid'));
    if (content.type === 'DIALOGUE') {
      const problem = dialogueProblem(content);
      if (problem) return setLocalError(t(`dialogue.problem.${problem.code}`, { n: 'turn' in problem ? problem.turn : 0 }));
    }
    if (content.type === 'WRITING' && !maxWordsValid(content.maxWords)) return setLocalError(t('writing.maxWordsInvalid'));
    // Phần chỉ có trong đề thi; trống là phần chung không tên.
    const sectionValue = lesson.exam ? section.trim() || undefined : undefined;
    save.mutate({ type, title: trimmed, points: isGraded(type) ? pointsValue : undefined, section: sectionValue, content: serialize(content) });
  }

  const error = localError ?? (save.isError ? (isApiError(save.error, 'ACTIVITY_INVALID') ? save.error.message : errorText(save.error)) : null);

  return (
    <form onSubmit={submit} className="mt-2 flex flex-col gap-5">
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{target.mode === 'new' ? t('newTitle', { type: tType(type) }) : t('editTitle', { type: tType(type) })}</h1>

      <div className="grid gap-3 sm:grid-cols-[1fr_9rem]">
        <TextInput label={t('title')} value={title} maxLength={200} onChange={setTitle} />
        {isGraded(type) ? <TextInput label={t('points')} hint={t('pointsHint')} inputMode="numeric" value={points} maxLength={4} onChange={setPoints} /> : null}
      </div>
      {lesson.exam ? (
        <div className="max-w-sm">
          <TextInput label={t('section')} hint={t('sectionHint')} value={section} maxLength={SECTION_MAX} list={sectionsId} onChange={setSection} />
          <datalist id={sectionsId}>
            {lesson.sections.map((name) => (
              <option key={name} value={name} />
            ))}
          </datalist>
        </div>
      ) : null}

      {content.type === 'CONTENT' ? <ContentEditor content={content} onChange={setContent} /> : null}
      {content.type === 'FLASHCARD' ? <FlashcardEditor content={content} onChange={setContent} /> : null}
      {content.type === 'MCQ' ? <McqEditor content={content} onChange={setContent} /> : null}
      {content.type === 'FILL_BLANK' ? <FillBlankEditor content={content} onChange={setContent} /> : null}
      {content.type === 'MATCH' ? <MatchEditor content={content} onChange={setContent} /> : null}
      {content.type === 'ORDER' ? <OrderEditor content={content} onChange={setContent} /> : null}
      {content.type === 'NUMERIC' ? <NumericEditor content={content} onChange={setContent} /> : null}
      {content.type === 'DIALOGUE' ? <DialogueEditor content={content} onChange={setContent} /> : null}
      {content.type === 'WRITING' ? <WritingEditor content={content} onChange={setContent} /> : null}

      {error ? <Notice tone="error">{error}</Notice> : null}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" variant="primary" className="h-11" pending={save.isPending}>{t('save')}</Button>
        <Link href={lesson.backHref} className="inline-flex h-11 items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium hover:bg-raised">{t('cancel')}</Link>
      </div>
    </form>
  );
}
