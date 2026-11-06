'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useState, type FormEvent } from 'react';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { ContentEditor } from '../content/Editor';
import { FillBlankEditor } from '../fill-blank/Editor';
import { FlashcardEditor } from '../flashcard/Editor';
import { MatchEditor } from '../match/Editor';
import { McqEditor } from '../mcq/Editor';
import { NumericEditor } from '../numeric/Editor';
import { OrderEditor } from '../order/Editor';
import { isRecord } from '../types';
import { TextInput } from './fields';
import { blankContent, hasInvalidGraph, isActivityType, isGraded, parseContent, parseDecimal, serialize, type ActivityType, type EContent } from './model';

type CourseTree = components['schemas']['CourseTree'];

/** Bài tập đang sửa, đọc từ `GET /api/admin/courses/{id}/activities/{id}` (bản CÓ ĐÁP ÁN, chỉ Studio). */
type Loaded = { type: ActivityType; title: string; points: number | null; content: EContent };

function parseLoaded(raw: unknown): Loaded | null {
  if (!isRecord(raw) || !isActivityType(raw.type) || typeof raw.title !== 'string') return null;
  const content = parseContent(raw.type, raw.content);
  return content ? { type: raw.type, title: raw.title, points: typeof raw.points === 'number' ? raw.points : null, content } : null;
}

type Props = { courseId: string } & ({ mode: 'edit'; activityId: string } | { mode: 'new'; lessonId: string; type: string });

/**
 * Soạn một bài tập (plan mục 4.8, tuần 4): tên, điểm và nội dung theo loại. Lưu xong quay về Studio. Api kiểm tra lại toàn bộ nội
 * dung (`ActivityCodec`): lỗi `ACTIVITY_INVALID` mang câu nói rõ chỗ sai (ví dụ "chỗ trống {{2}} chưa có đáp án") và hiện nguyên văn.
 * Loại bài không đổi được sau khi tạo (xoá rồi tạo lại).
 */
export function ActivityEditorScreen(props: Props) {
  const t = useTranslations('centerAdmin.activityEditor');
  const errorText = useErrorMessage();
  const isEdit = props.mode === 'edit';
  const activityId = props.mode === 'edit' ? props.activityId : '';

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

  const back = <Link href={`/admin/courses/${props.courseId}`} className="text-sm text-muted underline-offset-2 hover:underline">{t('back')}</Link>;

  if (props.mode === 'new') {
    if (!isActivityType(props.type)) return <div className="flex flex-col gap-3">{back}<Notice tone="error">{t('unknownType')}</Notice></div>;
    return <div className="max-w-[880px]">{back}<EditorForm courseId={props.courseId} target={{ mode: 'new', lessonId: props.lessonId }} type={props.type} initial={null} /></div>;
  }
  if (loaded.isPending) return <p className="text-sm text-muted">…</p>;
  if (loaded.isError) return <div className="flex flex-col gap-3">{back}<Notice tone="error">{errorText(loaded.error)}</Notice></div>;
  if (!loaded.data) return <div className="flex flex-col gap-3">{back}<Notice tone="error">{t('unreadable')}</Notice></div>;
  return <div className="max-w-[880px]">{back}<EditorForm courseId={props.courseId} target={{ mode: 'edit', activityId: props.activityId }} type={loaded.data.type} initial={loaded.data} /></div>;
}

type Target = { mode: 'new'; lessonId: string } | { mode: 'edit'; activityId: string };

// `initial` null = bài mới: nội dung trống dựng trong `useState` lười, không phải lúc render (blankContent sinh uuid; AGENTS.md cấm
// đọc giá trị ngẫu nhiên lúc render).
function EditorForm({ courseId, target, type, initial }: { courseId: string; target: Target; type: ActivityType; initial: Loaded | null }) {
  const t = useTranslations('centerAdmin.activityEditor');
  const tType = useTranslations('centerAdmin.activityType');
  const errorText = useErrorMessage();
  const router = useRouter();
  const queryClient = useQueryClient();
  const [title, setTitle] = useState(initial?.title ?? '');
  const [points, setPoints] = useState(initial?.points == null ? '' : String(initial.points));
  const [content, setContent] = useState<EContent>(() => initial?.content ?? blankContent(type));
  const [localError, setLocalError] = useState<string | null>(null);

  const save = useMutation({
    mutationFn: (body: { type: ActivityType; title: string; points: number | undefined; content: Record<string, unknown> }) =>
      target.mode === 'new'
        ? api.post<CourseTree>(`/api/admin/courses/${courseId}/lessons/${target.lessonId}/activities`, body)
        : api.put<CourseTree>(`/api/admin/courses/${courseId}/activities/${target.activityId}`, body),
    onSuccess: (tree) => {
      queryClient.setQueryData(['admin', 'course', courseId], tree);
      void queryClient.invalidateQueries({ queryKey: ['admin', 'activity', courseId] });
      router.push(`/admin/courses/${courseId}`);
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
    save.mutate({ type, title: trimmed, points: isGraded(type) ? pointsValue : undefined, content: serialize(content) });
  }

  const error = localError ?? (save.isError ? (isApiError(save.error, 'ACTIVITY_INVALID') ? save.error.message : errorText(save.error)) : null);

  return (
    <form onSubmit={submit} className="mt-2 flex flex-col gap-5">
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{target.mode === 'new' ? t('newTitle', { type: tType(type) }) : t('editTitle', { type: tType(type) })}</h1>

      <div className="grid gap-3 sm:grid-cols-[1fr_9rem]">
        <TextInput label={t('title')} value={title} maxLength={200} onChange={setTitle} />
        {isGraded(type) ? <TextInput label={t('points')} hint={t('pointsHint')} inputMode="decimal" value={points} maxLength={4} onChange={setPoints} /> : null}
      </div>

      {content.type === 'CONTENT' ? <ContentEditor content={content} onChange={setContent} /> : null}
      {content.type === 'FLASHCARD' ? <FlashcardEditor content={content} onChange={setContent} /> : null}
      {content.type === 'MCQ' ? <McqEditor content={content} onChange={setContent} /> : null}
      {content.type === 'FILL_BLANK' ? <FillBlankEditor content={content} onChange={setContent} /> : null}
      {content.type === 'MATCH' ? <MatchEditor content={content} onChange={setContent} /> : null}
      {content.type === 'ORDER' ? <OrderEditor content={content} onChange={setContent} /> : null}
      {content.type === 'NUMERIC' ? <NumericEditor content={content} onChange={setContent} /> : null}

      {error ? <Notice tone="error">{error}</Notice> : null}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" variant="primary" className="h-11" pending={save.isPending}>{t('save')}</Button>
        <Link href={`/admin/courses/${courseId}`} className="inline-flex h-11 items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium hover:bg-raised">{t('cancel')}</Link>
      </div>
    </form>
  );
}
