'use client';

import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useCallback, useEffect, useId, useRef, useState } from 'react';
import { CodeTextEditor } from '@/features/activities/code-text/Editor';
import { AppBuilderEditor } from '@/features/workshop/Editor';
import { CodeGridEditor } from '@/features/activities/code-grid/Editor';
import { ContentEditor } from '@/features/activities/content/Editor';
import { DialogueEditor } from '@/features/activities/dialogue/Editor';
import { buildSaveBody, parseLoaded } from '@/features/activities/editor/draft';
import { TextInput } from '@/features/activities/editor/fields';
import { FillBlankEditor } from '@/features/activities/fill-blank/Editor';
import { FlashcardEditor } from '@/features/activities/flashcard/Editor';
import { MatchEditor } from '@/features/activities/match/Editor';
import { McqEditor } from '@/features/activities/mcq/Editor';
import { NumericEditor } from '@/features/activities/numeric/Editor';
import { OrderEditor } from '@/features/activities/order/Editor';
import { PassageEditor } from '@/features/activities/passage/Editor';
import { SpeakingEditor } from '@/features/activities/speaking/Editor';
import { WritingEditor } from '@/features/activities/writing/Editor';
import { blankContent, isGraded, isHintable, type ActivityType, type EContent } from '@/features/activities/editor/model';
import { api, isApiError } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { Switch } from '@/shared/ui/Switch';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { SECTION_MAX, courseKey, type CourseTree } from '../courseTree';
import { previewKey } from './LessonCanvas';

/** Trạng thái tự lưu, hiện ở thanh trên của trình soạn. */
export type SaveState =
  | { kind: 'idle' }
  | { kind: 'saving' }
  | { kind: 'saved'; at: Date }
  | { kind: 'invalid'; message: string }
  | { kind: 'error'; message: string };

/** Sau chừng này lặng (không gõ thêm) thì tự lưu. Lựa chọn trải nghiệm, không phải luật nghiệp vụ. */
const AUTOSAVE_MS = 1200;

export type PropertiesMode = { kind: 'edit'; id: string } | { kind: 'new'; type: ActivityType };

type Props = {
  courseId: string;
  lessonId: string;
  /** Bài học là đề thi: bài tập có ô Phần (tên phần, kỹ năng) và có loại Bài viết. */
  exam: boolean;
  /** Tên các phần đã có của đề, gợi ý cho ô Phần. */
  sections: string[];
  /** Phần điền sẵn cho bài mới (phần đang mở ở màn soạn đề). */
  initialSection: string;
  /** Tên điền sẵn cho bài mới (chủ đề của gợi ý "Làm theo mẫu"); rỗng thì tên mặc định theo loại bài. */
  initialTitle?: string;
  mode: PropertiesMode;
  busy: boolean;
  onSaveState: (state: SaveState) => void;
  /** Bài mới đã tạo xong: id của nó, để màn chuyển sang sửa bài đó. */
  onCreated: (id: string) => void;
  onDelete: () => void;
  /** Bỏ bài mới chưa lưu. */
  onDiscard: () => void;
  /** Màn cha đặt true khi cả bài học sắp bị xoá: lúc đóng form không lưu nốt. */
  skipFlush: () => boolean;
};

/**
 * Cột "Thuộc tính" (Figma V6-03, cột phải): tên, điểm và nội dung của bài đang chọn, kèm nút xoá. TỰ LƯU sau khi ngừng gõ một lúc
 * (như "Đã lưu nháp" của Figma): bài hợp lệ thì lưu, chưa hợp lệ thì báo lý do ở thanh trên và giữ nguyên trên màn hình. Bài mới
 * chỉ được tạo ở lần tự lưu đầu tiên hợp lệ. Api vẫn kiểm tra lại toàn bộ (`ActivityCodec`).
 */
export function ActivityProperties(props: Props) {
  const t = useTranslations('centerAdmin.lessonEditor');
  const errorText = useErrorMessage();
  const editId = props.mode.kind === 'edit' ? props.mode.id : '';
  const loaded = useQuery({
    queryKey: ['admin', 'activity', props.courseId, editId],
    queryFn: async () => parseLoaded(await api.get<unknown>(`/api/admin/courses/${props.courseId}/activities/${editId}`)),
    enabled: props.mode.kind === 'edit',
    // Bản nháp đang sửa không được tải lại đè lên; đóng bài là bỏ cache (gcTime 0) để lần mở sau luôn lấy bản mới, như màn soạn một bài.
    staleTime: Infinity,
    gcTime: 0,
    refetchOnWindowFocus: false,
  });

  if (props.mode.kind === 'edit') {
    if (loaded.isPending) return <p className="text-sm text-muted">…</p>;
    if (loaded.isError) return <Notice tone="error">{errorText(loaded.error)}</Notice>;
    if (!loaded.data) return <Notice tone="error">{t('unreadable')}</Notice>;
    return <PropertiesForm key={props.mode.id} {...props} type={loaded.data.type} initial={{ title: loaded.data.title, points: loaded.data.points == null ? '' : String(loaded.data.points), section: loaded.data.section, hintEnabled: loaded.data.hintEnabled, content: loaded.data.content }} />;
  }
  return <PropertiesForm key={`new-${props.mode.type}`} {...props} type={props.mode.type} initial={null} />;
}

type Initial = { title: string; points: string; section: string; hintEnabled: boolean; content: EContent };

function PropertiesForm({ courseId, lessonId, exam, sections, initialSection, initialTitle, mode, busy, onSaveState, onCreated, onDelete, onDiscard, skipFlush, type, initial }: Props & { type: ActivityType; initial: Initial | null }) {
  const t = useTranslations('centerAdmin.lessonEditor');
  const tEditor = useTranslations('centerAdmin.activityEditor');
  const tType = useTranslations('centerAdmin.activityType');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [title, setTitle] = useState(initial?.title ?? (initialTitle || tType(type)));
  const [points, setPoints] = useState(initial?.points ?? '');
  const [section, setSection] = useState(initial?.section ?? initialSection);
  const [hintEnabled, setHintEnabled] = useState(initial?.hintEnabled ?? false);
  const sectionsId = useId();
  // Nội dung trống dựng trong useState lười (blankContent sinh uuid: không đọc giá trị ngẫu nhiên lúc render, AGENTS.md).
  const [content, setContent] = useState<EContent>(() => initial?.content ?? blankContent(type));
  const [version, setVersion] = useState(0);
  const [saving, setSaving] = useState(false);
  const [confirming, setConfirming] = useState(false);
  // Chỉ dùng giá trị nguyên thuỷ của `mode` trong `persist`: object `mode` mới ở mỗi lần màn cha render, sẽ làm bộ đếm tự lưu đặt lại.
  const isNew = mode.kind === 'new';
  const activityId = mode.kind === 'edit' ? mode.id : '';

  // Mọi giá trị đổi theo từng lần render nằm trong một ref, để `persist` đứng yên và bộ đếm lùi không bị đặt lại mỗi lần render.
  const ctx = useRef({ title, points, section, hintEnabled, content, version, tEditor, errorText, onSaveState, onCreated, skipFlush });
  useEffect(() => {
    ctx.current = { title, points, section, hintEnabled, content, version, tEditor, errorText, onSaveState, onCreated, skipFlush };
  });
  const savedVersion = useRef(0);
  const inflight = useRef(false);
  // Id của bài mới sau khi tạo xong. Có id rồi thì các lần lưu sau là sửa bài đó (PUT), không bao giờ tạo lần hai; màn chỉ chuyển sang
  // sửa bài khi không còn thay đổi nào chưa lưu (`persist`), nên phần gõ thêm lúc chờ tạo không bị mất.
  const createdId = useRef<string | null>(null);
  const mounted = useRef(true);
  // Bài bị xoá hay bỏ chủ ý thì lúc đóng form không lưu nốt (không tạo lại bài vừa bỏ, không ghi lên bài đã xoá).
  const abandoned = useRef(false);
  // Lần lưu gần nhất không hợp lệ hoặc lỗi: còn thay đổi chưa lưu được, dù không có lần lưu nào đang chờ.
  const unsavedProblem = useRef(false);

  const persist = useCallback(async () => {
    const current = ctx.current;
    const before = knownActivityIds(queryClient.getQueryData<CourseTree>(courseKey(courseId)), lessonId);
    const built = buildSaveBody({ type, title: current.title, points: current.points, content: current.content, section: current.section, hintEnabled: current.hintEnabled, exam, t: current.tEditor });
    if ('error' in built) {
      unsavedProblem.current = true;
      current.onSaveState({ kind: 'invalid', message: built.error });
      return;
    }
    const creating = isNew && createdId.current === null;
    const targetId = isNew ? createdId.current : activityId;
    const startedVersion = current.version;
    savedVersion.current = startedVersion;
    inflight.current = true;
    if (mounted.current) setSaving(true);
    current.onSaveState({ kind: 'saving' });
    try {
      const tree = creating
        ? await api.post<CourseTree>(`/api/admin/courses/${courseId}/lessons/${lessonId}/activities`, built.body)
        : await api.put<CourseTree>(`/api/admin/courses/${courseId}/activities/${targetId}`, built.body);
      queryClient.setQueryData(courseKey(courseId), tree);
      unsavedProblem.current = false;
      if (!creating) void queryClient.invalidateQueries({ queryKey: previewKey(courseId, targetId ?? '') });
      ctx.current.onSaveState({ kind: 'saved', at: new Date() });
      if (creating) {
        // Bài vừa tạo là id có trong cây mới mà chưa có trước đó (không giả định nó nằm cuối: người khác có thể thêm bài cùng lúc).
        createdId.current = newestActivity(tree, lessonId, before) ?? null;
      }
      // Chuyển sang sửa bài vừa tạo khi không còn gõ thêm (có gõ thêm thì lần lưu kế tiếp ghi nốt rồi mới chuyển).
      if (isNew && createdId.current && mounted.current && ctx.current.version === startedVersion) ctx.current.onCreated(createdId.current);
    } catch (error) {
      // Lần lưu hỏng thì KHÔNG tự thử lại (sẽ lặp mãi khi lỗi không đổi): lần gõ kế tiếp mới lưu lại.
      unsavedProblem.current = true;
      ctx.current.onSaveState({ kind: 'error', message: isApiError(error, 'ACTIVITY_INVALID') ? error.message : ctx.current.errorText(error) });
    } finally {
      inflight.current = false;
      if (mounted.current) setSaving(false);
    }
  }, [activityId, courseId, exam, isNew, lessonId, queryClient, type]);

  // Ngừng gõ một lúc thì tự lưu. Đang lưu thì chờ xong rồi xét lại (có gõ thêm trong lúc lưu thì lưu tiếp).
  useEffect(() => {
    if (version === 0 || version === savedVersion.current || saving) return;
    const timer = setTimeout(() => void persist(), AUTOSAVE_MS);
    return () => clearTimeout(timer);
  }, [version, saving, persist]);

  // Đóng bài (chọn bài khác, rời màn) khi còn phần chưa lưu thì lưu nốt; bộ lưu không phụ thuộc component còn sống.
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      // Đang tạo bài mới (POST chưa xong, chưa có id) thì không lưu nốt: sẽ tạo lần hai. Lần lưu đang chạy vẫn ghi phần đã gõ.
      if (abandoned.current || ctx.current.skipFlush() || ctx.current.version <= savedVersion.current || (isNew && createdId.current === null && inflight.current)) return;
      void persist();
    };
  }, [persist, isNew]);

  // Đóng tab khi còn thay đổi chưa lưu thì hỏi lại.
  useEffect(() => {
    const warn = (event: BeforeUnloadEvent) => {
      if (ctx.current.version > savedVersion.current || inflight.current || unsavedProblem.current) event.preventDefault();
    };
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, []);

  const touch = () => setVersion((v) => v + 1);
  const changeContent = (next: EContent) => {
    setContent(next);
    touch();
  };

  return (
    <section aria-labelledby="props-title" className="flex min-w-0 flex-col gap-4">
      <h2 id="props-title" className="text-xs font-semibold tracking-[0.05em] text-muted uppercase">
        {t('properties', { type: tType(type) })}
      </h2>
      {mode.kind === 'new' ? <Notice tone="info">{t('newHint')}</Notice> : null}

      <div className="grid gap-3 sm:grid-cols-[1fr_8rem] lg:grid-cols-1 xl:grid-cols-[1fr_8rem]">
        <TextInput label={tEditor('title')} value={title} maxLength={200} onChange={(value) => { setTitle(value); touch(); }} />
        {isGraded(type) ? <TextInput label={tEditor('points')} hint={tEditor('pointsHint')} inputMode="numeric" value={points} maxLength={4} onChange={(value) => { setPoints(value); touch(); }} /> : null}
      </div>

      {exam ? (
        <div className="max-w-sm">
          <TextInput label={tEditor('section')} hint={tEditor('sectionHint')} value={section} maxLength={SECTION_MAX} list={sectionsId} onChange={(value) => { setSection(value); touch(); }} />
          <datalist id={sectionsId}>
            {sections.map((name) => (
              <option key={name} value={name} />
            ))}
          </datalist>
        </div>
      ) : null}

      {isHintable(type, exam) ? (
        <Switch label={tEditor('autoHint')} hint={tEditor('autoHintHint')} checked={hintEnabled} onChange={(next) => { setHintEnabled(next); touch(); }} />
      ) : null}

      {content.type === 'CONTENT' ? <ContentEditor content={content} onChange={changeContent} /> : null}
      {content.type === 'FLASHCARD' ? <FlashcardEditor content={content} onChange={changeContent} /> : null}
      {content.type === 'MCQ' ? <McqEditor content={content} onChange={changeContent} /> : null}
      {content.type === 'FILL_BLANK' ? <FillBlankEditor content={content} onChange={changeContent} /> : null}
      {content.type === 'MATCH' ? <MatchEditor content={content} onChange={changeContent} /> : null}
      {content.type === 'ORDER' ? <OrderEditor content={content} onChange={changeContent} /> : null}
      {content.type === 'NUMERIC' ? <NumericEditor content={content} onChange={changeContent} /> : null}
      {content.type === 'DIALOGUE' ? <DialogueEditor content={content} onChange={changeContent} /> : null}
      {content.type === 'WRITING' ? <WritingEditor content={content} onChange={changeContent} /> : null}
      {content.type === 'SPEAKING' ? <SpeakingEditor content={content} onChange={changeContent} /> : null}
      {content.type === 'CODE_GRID' ? <CodeGridEditor content={content} onChange={changeContent} /> : null}
      {content.type === 'PASSAGE' ? <PassageEditor content={content} onChange={changeContent} /> : null}
      {content.type === 'CODE_TEXT' ? <CodeTextEditor content={content} onChange={changeContent} /> : null}
      {content.type === 'APP_BUILDER' ? <AppBuilderEditor content={content} onChange={changeContent} /> : null}

      <div className="mt-2 border-t border-rule pt-4">
        {mode.kind === 'new' ? (
          <Button onClick={() => { abandoned.current = true; onDiscard(); }}>{t('discard')}</Button>
        ) : confirming ? (
          <div className="flex flex-wrap items-center gap-2">
            <Button variant="danger" className="h-11" pending={busy} onClick={() => { setConfirming(false); abandoned.current = true; onDelete(); }}>
              {t('confirmDelete')}
            </Button>
            <Button className="h-11" onClick={() => setConfirming(false)}>
              {t('cancel')}
            </Button>
          </div>
        ) : (
          <Button variant="danger" className="h-11" onClick={() => setConfirming(true)}>
            {t('delete')}
          </Button>
        )}
      </div>
    </section>
  );
}

/** Id các bài tập của bài học trong cây đã có (trống nếu chưa có cây). */
function knownActivityIds(tree: CourseTree | undefined, lessonId: string): Set<string> {
  const lesson = (tree?.modules ?? []).flatMap((module) => module.lessons ?? []).find((entry) => entry.id === lessonId);
  return new Set((lesson?.activities ?? []).flatMap((activity) => (activity.id ? [activity.id] : [])));
}

/** Bài mới nhất trong cây mới mà trước đó chưa có; nhiều bài mới cùng lúc (người khác thêm) thì lấy bài cuối. */
function newestActivity(tree: CourseTree, lessonId: string, before: Set<string>): string | undefined {
  const lesson = (tree.modules ?? []).flatMap((module) => module.lessons ?? []).find((entry) => entry.id === lessonId);
  return (lesson?.activities ?? []).filter((activity) => activity.id && !before.has(activity.id)).at(-1)?.id;
}
