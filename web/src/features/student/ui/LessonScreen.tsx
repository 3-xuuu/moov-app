'use client';

import { useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useSearchParams } from 'next/navigation';
import { useEffect, useMemo, useRef, useState, type CSSProperties } from 'react';
import { ActivityRunner, type AttemptSummary } from '@/features/activities/ActivityRunner';
import { hasStages, stageOf } from '@/features/activities/story/scenes';
import { speakingRoomOf } from '@/features/activities/talk/parts';
import { parseActivity } from '@/features/activities/types';
import { ApiError, api } from '@/shared/api/http';
import { getLesson, putLesson } from '../offline/store';
import { useOfflineStudentId } from '../offline/useOfflineStudent';
import type { components } from '@/shared/api/schema';
import { WORLD_MAP_THEME, worldOfCourse } from '@/shared/worlds';
import { ArrowLeftIcon, MapIcon } from './hub/icons';
import { CARD, FOCUS } from './hub/styles';
import { CourseWelcome, courseOverviewKey } from './intro/CourseOverview';
import { readIntroSeen } from './intro/frames';
import { LessonComplete, type SessionStats } from './lesson/LessonComplete';
import { StageBar } from './lesson/StageBar';
import { TheoryPanel, theoryOf } from './lesson/TheoryPanel';
import { flattenLessons, type CourseState } from './map/model';
import { reviewPath, startIndex } from './review/model';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { StudentError } from './StudentError';
import { useAiStatus } from './ai/ai';
import { SelectionLookup } from './lookup/SelectionLookup';
import { PracticeRaceBar } from './arena/PracticeRaceBar';
import { useStudentBrand } from './brandContext';
import { SceneBackdrop, ScenePicker, useSceneSlug } from './scene/SceneBackdrop';
import { SCENE_CARD, sceneVars } from './scene/theme';
import { SpeakingRoom } from './speaking-room/SpeakingRoom';
import { useStudentMe } from './useStudentMe';

/** Bài thực hành có khung làm bài riêng (Sân khấu Bé, Sân khấu Khối, Xưởng App). */
const PROJECT_TYPES = new Set(['BLOCK_JR', 'BLOCK_STAGE', 'APP_BUILDER']);

type LessonView = components['schemas']['LessonView'];

/** Khoá cache của một bài học: `ActivityRunner` cập nhật cờ `done` ở đây sau mỗi lần nộp. */
export const lessonKey = (courseId: string, lessonId: string) => ['student', 'lesson', courseId, lessonId] as const;

/**
 * Làm một bài học (Figma V1-05 tới V1-13, V3-09 tới V3-12): từng bài tập một, nộp rồi mới sang bài kế. Bài học tải MỘT lần
 * (không tự tải lại khi quay lại tab): tải lại sẽ xáo lại ORDER và MATCH giữa chừng. URL ký của ảnh, audio sống 1 giờ nên cũng
 * không cần tải lại trong một buổi làm bài.
 */
function isPictureOnly(content: unknown): boolean {
  const blocks = (content as { blocks?: unknown } | null | undefined)?.blocks;
  return Array.isArray(blocks) && blocks.length > 0 && blocks.every((block) => (block as { type?: unknown } | null)?.type === 'IMAGE');
}

export function LessonScreen({ courseId, lessonId }: { courseId: string; lessonId: string }) {
  // Đọc bằng useSearchParams (không bằng window.location: chuyển trang bằng Link dựng màn trước khi địa chỉ đổi); trang cha bọc Suspense.
  const params = useSearchParams();
  const startId = params.get('activity');
  const only = params.get('only');
  const t = useTranslations('student.learn');
  const me = useStudentMe();
  const studentId = useOfflineStudentId();
  // Bản đọc từ máy (mất mạng) hết hạn ngay: có mạng lại thì tải bản mới.
  const fromHeld = useRef(false);
  const [openedOffline, setOpenedOffline] = useState(false);
  const signedIn = me.data != null || (me.isError && studentId !== undefined);
  const lesson = useQuery({
    networkMode: 'always',
    queryKey: lessonKey(courseId, lessonId),
    // Mất mạng (U17): mở lại bản chữ đã giữ trên máy (bài đang mở hoặc bài kế tiếp của lần học trước); không có thì báo lỗi như thường.
    queryFn: async () => {
      try {
        const fresh = await api.get<LessonView>(`/api/student/courses/${courseId}/lessons/${lessonId}`);
        fromHeld.current = false;
        if (studentId) void putLesson(studentId, courseId, lessonId, fresh);
        return fresh;
      } catch (error) {
        if (error instanceof ApiError && error.code === 'NETWORK' && studentId) {
          const held = await getLesson(studentId, courseId, lessonId);
          if (held) {
            fromHeld.current = true;
            setOpenedOffline(true);
            return held as LessonView;
          }
        }
        throw error;
      }
    },
    enabled: signedIn,
    staleTime: () => (fromHeld.current ? 0 : 30 * 60_000),
    refetchOnWindowFocus: false,
  });
  const overviewStudentId = me.data?.student?.id;
  const needsOverview = !openedOffline && !!overviewStudentId && !readIntroSeen(courseOverviewKey(overviewStudentId, courseId));
  const course = useQuery({
    queryKey: ['student', 'course', courseId],
    queryFn: () => api.get<CourseState>(`/api/student/courses/${courseId}`),
    enabled: needsOverview && lesson.isSuccess,
  });

  if (me.isPending || (signedIn && lesson.isPending)) return <p className="px-4 pt-[max(env(safe-area-inset-top),1.5rem)] text-site-muted">…</p>;
  if (!signedIn) {
    return (
      <div className="mx-auto max-w-md px-4 pt-[max(env(safe-area-inset-top),1.5rem)]">
        <Link href="/" className={`font-display font-bold text-site-navy underline ${FOCUS}`}>
          {t('signIn')}
        </Link>
      </div>
    );
  }
  if (lesson.isError) {
    return (
      <div className={`mx-4 mt-[max(env(safe-area-inset-top),1.5rem)] max-w-xl p-5 sm:mx-auto ${CARD}`}>
        <StudentError error={lesson.error} onResolved={() => void lesson.refetch()} onRetry={() => void lesson.refetch()} />
      </div>
    );
  }
  if (!lesson.data) return null;
  const all = lesson.data.activities ?? [];
  const filtered = only && ['LISTENING', 'SPEAKING', 'READING', 'WRITING'].includes(only) && lesson.data.kind !== 'EXAM'
    ? all.filter((activity, index) => {
        if (activity.skill === only) return true;
        const blocks = (activity.content as { blocks?: { type: string }[] })?.blocks;
        return activity.type === 'CONTENT' && blocks?.length === 1 && blocks[0]?.type === 'IMAGE'
          && all[index + 1]?.skill === only;
      })
    : all;
  if (needsOverview && course.isPending && course.fetchStatus === 'fetching') return <p className="p-4 text-site-muted">…</p>;
  return (
    <CourseWelcome key={courseId} courseId={courseId} course={openedOffline ? undefined : course.data} studentId={overviewStudentId} destination="lesson">
      <LessonPlayer courseId={courseId} lessonId={lessonId} lesson={{ ...lesson.data, activities: filtered }} startId={startId} />
    </CourseWelcome>
  );
}

/**
 * Tách khỏi `LessonScreen` để bài tập bắt đầu được chọn MỘT lần lúc mount (bài đầu tiên chưa làm). Nếu tính lúc render từ
 * cờ `done` thì sau khi nộp, cờ đổi và màn hình nhảy sang bài kế ngay, mất phần kết quả. Cũng gom số liệu của buổi làm bài
 * (XP, số câu đúng, thời gian) cho màn hoàn thành.
 */
function LessonPlayer({ courseId, lessonId, lesson, startId }: { courseId: string; lessonId: string; lesson: LessonView; startId: string | null }) {
  const t = useTranslations('student.learn');
  const skill = useSearchParams().get('only');
  const practice = skill && ['LISTENING', 'SPEAKING', 'READING', 'WRITING'].includes(skill) && lesson.kind !== 'EXAM'
    ? `/practice/${skill.toLowerCase()}` : null;
  const activities = useMemo(() => lesson.activities ?? [], [lesson.activities]);
  // `?activity=<id>` (nút "Làm lại" của màn xem lại) bắt đầu ở bài tập đó. Chọn MỘT lần lúc mount, như bài đầu tiên chưa làm.
  const [index, setIndex] = useState(
    () => startIndex(activities.map((activity) => activity.id), startId) ?? Math.max(0, activities.findIndex((activity) => !activity.done)),
  );
  const [hintPanelSlot, setHintPanelSlot] = useState<HTMLElement | null>(null);
  const [hintButtonSlot, setHintButtonSlot] = useState<HTMLElement | null>(null);
  const [hintOpen, setHintOpen] = useState(false);
  const [stats, setStats] = useState<SessionStats>({ xp: 0, graded: 0, correct: 0, streak: null, seconds: null, chests: [] });
  // Giờ bắt đầu đọc trong effect, không lúc render (AGENTS.md, mục Hydration).
  const startedAt = useRef<number | null>(null);
  useEffect(() => {
    startedAt.current = Date.now();
  }, []);
  // Sườn khoá (đã có trong cache nếu em đi từ bản đồ): tên khoá, thế giới, số thứ tự bài, bài tiếp theo.
  const course = useQuery({ queryKey: ['student', 'course', courseId], queryFn: () => api.get<CourseState>(`/api/student/courses/${courseId}`) });
  const studentId = useOfflineStudentId();
  // Giữ trên máy phần chữ của bài kế tiếp (U17) để mở được khi mất mạng. Chỉ bài thường (đề thi, luyện nói, Đấu trường cần mạng), mỗi bài một lần.
  const prefetched = useRef<string | null>(null);
  useEffect(() => {
    if (!studentId || !course.data) return;
    const all = flattenLessons(course.data);
    const position = all.findIndex((item) => item.lesson.id === lessonId);
    const after = position >= 0 ? all.slice(position + 1).find((item) => item.lesson.kind !== 'EXAM') : undefined;
    const nextId = after?.lesson.id;
    if (!nextId || prefetched.current === nextId || !navigator.onLine) return;
    prefetched.current = nextId;
    void api.get<LessonView>(`/api/student/courses/${courseId}/lessons/${nextId}`).then((next) => putLesson(studentId, courseId, nextId, next)).catch(() => {
      prefetched.current = null;
    });
  }, [studentId, course.data, courseId, lessonId]);

  const current = activities[index];
  // Bài "Nội dung" chỉ chứa ảnh là hình đi kèm câu hỏi kế tiếp (dạng Điền chỗ trống, Nối cặp, Sắp xếp không có chỗ cho ảnh): gọi là "Hình", không phải "Lý thuyết".
  const typeKey = current?.type === 'CONTENT' && isPictureOnly(current.content) ? 'FIGURE' : (current?.type ?? 'CONTENT');
  // Chặng của từng bài tập (Nhóm 13): CONTENT theo `phase`, loại khác là Nhiệm vụ. Không CONTENT nào có `phase` thì giữ header cũ "bước n/tổng · loại".
  const stages = useMemo(
    () =>
      activities.map((activity) => {
        const parsed = activity.type === 'CONTENT' ? parseActivity(activity.type, activity.content) : null;
        return { type: activity.type, phase: parsed?.type === 'CONTENT' ? parsed.phase : undefined };
      }),
    [activities],
  );
  const staged = hasStages(stages);
  // Khung gợi ý ẩn tới khi em bấm nút bóng đèn (Nhóm 14, U1): cột phải chỉ có lúc khung mở, bình thường thẻ câu hỏi được trọn bề ngang. Em trả lời đúng khi khung đang mở thì cột vẫn giữ
  // tới câu sau, để thẻ không giãn ra giữa lúc em đọc kết quả.
  // Bài thực hành (Stage/JR/App) chiếm hết bề ngang và khung làm bài rộng hơn cột còn lại, nên gợi ý nằm dưới kết quả thay vì cột phải (tránh đè lên trình soạn).
  const aiStatus = useAiStatus();
  const hintUsable = !PROJECT_TYPES.has(current?.type ?? '') && !!current?.hintAvailable && !!aiStatus.data?.hintEnabled && !!aiStatus.data.parentAllowed;
  const hintColumn = hintUsable && hintOpen;
  const total = activities.length;
  const format = useFormatter();
  // Kim cương chỉ hiện khi AI bật và phụ huynh cho dùng (như HUD ở trang chủ); số dư đổi ngay khi em xin gợi ý (HintPanel làm mới trạng thái AI).
  const showGems = !!aiStatus.data?.enabled && !!aiStatus.data.parentAllowed;

  const record = (summary: AttemptSummary) =>
    setStats((old) => ({
      xp: old.xp + summary.xpGained,
      // Độ chính xác chỉ tính lần làm ĐẦU của mỗi bài (`counted`, như điểm): làm lại sau khi sai không thêm câu vào "đúng X/Y".
      graded: old.graded + (summary.graded && summary.counted ? 1 : 0),
      correct: old.correct + (summary.graded && summary.counted && summary.correct ? 1 : 0),
      streak: summary.streak ?? old.streak,
      seconds: old.seconds,
      // Mỗi rương chặng chỉ một lần (mỗi chặng một rương); nhận ở màn hoàn thành, hoặc sau ở `/quests`.
      chests: summary.chest && !old.chests.some((chest) => chest.moduleId === summary.chest?.moduleId) ? [...old.chests, summary.chest] : old.chests,
    }));
  // Sang câu khác thì khung gợi ý về đóng.
  const goTo = (target: number) => {
    setHintOpen(false);
    setIndex(target);
  };
  const next = () => {
    if (index + 1 >= total && startedAt.current !== null) {
      const seconds = Math.round((Date.now() - startedAt.current) / 1000);
      setStats((old) => ({ ...old, seconds }));
    }
    goTo(index + 1);
  };

  const lessons = course.data ? flattenLessons(course.data) : [];
  const position = lessons.findIndex((item) => item.lesson.id === lessonId);
  const world = course.data ? worldOfCourse(course.data.courseId ?? courseId, course.data.world) : null;
  const slug = useSceneSlug(world?.slug ?? null);
  const tw = useTranslations('student.worlds');
  const kicker = [world ? tw(world.slug) : null, course.data?.title, position >= 0 ? t('lessonKicker', { n: position + 1, title: lesson.title ?? '' }) : lesson.title]
    .filter(Boolean)
    .join(' · ');

  // Khung theo màu thế giới (`--map-*`, như bản đồ): chỉ bài dẫn chuyện, để bài cũ giữ nguyên. Vùng nội dung vẫn là thẻ trắng.
  const theme = staged && world ? WORLD_MAP_THEME[world.slug] : null;
  const project = !!current && PROJECT_TYPES.has(current.type ?? '');
  const theory = useMemo(() => theoryOf(activities), [activities]);
  const [theoryOpen, setTheoryOpen] = useState(false);
  const headerRef = useRef<HTMLElement>(null);
  const [headerH, setHeaderH] = useState(72);
  useEffect(() => {
    if (headerRef.current) setHeaderH(headerRef.current.getBoundingClientRect().height);
  }, [theoryOpen, project]);
  const wide = useStudentBrand().layout.lesson === 'WIDE';
  const showTheory = project && theoryOpen && theory.length > 0;
  // Đề nói (Nhóm 15) dùng khung phòng nói riêng; bài học khác đi tiếp như cũ.
  const room = useMemo(() => (lesson.kind === 'EXAM' ? null : speakingRoomOf(activities)), [lesson.kind, activities]);
  if (room) {
    const after = position >= 0 ? (lessons.slice(position + 1).find((item) => (item.lesson.activitiesTotal ?? 0) > 0) ?? null) : null;
    return <SpeakingRoom courseId={courseId} lessonId={lessonId} lesson={lesson} room={room} index={index} setIndex={setIndex} onNext={next} onResult={record} stats={stats} next={after} />;
  }
  return (
    <div
      className={`relative isolate flex ${project ? 'h-dvh overflow-hidden' : 'min-h-dvh'} flex-col ${theme ? 'bg-[var(--map-bg)]' : ''}`}
      style={{ ...(theme ? { '--map-bg': theme.bg, '--map-main': theme.main, '--map-edge': theme.edge, '--map-soft': theme.soft } : {}), '--lesson-header': `${headerH}px` } as CSSProperties}
    >
      {/* Bài lập trình toàn màn hình không có nền cảnh: trình soạn đã chiếm hết chỗ. */}
      {project ? null : <SceneBackdrop world={world?.slug ?? null} />}
      <header ref={headerRef} className={`sticky top-0 z-20 shrink-0 border-b-2 bg-white pt-[env(safe-area-inset-top)] ${theme ? 'border-[var(--map-main)]' : 'border-site-lift'}`}>
        <div className="mx-auto flex w-full max-w-[1440px] items-center gap-2 px-3 py-2.5 sm:gap-3 sm:px-7 lg:gap-6 lg:py-3">
          <Link
            href={practice ?? `/courses/${courseId}`}
            aria-label={t('toMap')}
            className={`flex h-12 shrink-0 items-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-3 font-display font-bold text-site-navy shadow-[0_3px_0_var(--site-lift)] lg:px-4 ${FOCUS}`}
          >
            <MapIcon size={20} />
            <span aria-hidden="true" className="hidden lg:inline">
              {t('toMap')}
            </span>
          </Link>
          {index > 0 ? (
            <button
              type="button"
              onClick={() => goTo(index - 1)}
              aria-label={t('previousActivity')}
              className={`inline-flex h-12 shrink-0 items-center gap-1.5 rounded-2xl border-2 border-site-lift bg-white px-3 font-display text-sm font-bold text-site-ink shadow-[0_3px_0_var(--site-lift)] ${FOCUS}`}
            >
              <ArrowLeftIcon size={18} />
              <span className="hidden sm:inline">{t('previousActivity')}</span>
            </button>
          ) : null}
          <div className="min-w-0 flex-1">
            {project && current ? (
              <>
                <p className="truncate font-display text-base leading-tight font-bold text-site-ink">{current.title}</p>
                <p className="num truncate text-xs font-semibold text-site-muted">
                  {t(`types.${typeKey}`)} · {t('question', { n: index + 1, total })}
                </p>
              </>
            ) : (
              <>
                <p className="hidden truncate text-sm text-site-muted lg:block">{kicker}</p>
                <h1 className="sr-only">{lesson.title}</h1>
                {staged && current ? <StageBar stage={stageOf(stages[index]?.type, stages[index]?.phase)} finished={false} /> : null}
                {staged && !current && total > 0 ? <StageBar stage="CLOSE" finished /> : null}
                {total > 0 && !staged ? (
                  <ProgressBar
                    done={Math.min(index, total)}
                    total={total}
                    label={t('lessonProgress')}
                    trackClass="h-3.5 bg-site-lift lg:mt-1.5"
                    fillClass="bg-site-cyan"
                  />
                ) : null}
                {current && !staged ? (
                  <p className="num mt-1 hidden font-display text-[13px] font-bold text-site-ink lg:block">
                    {t('step', { n: index + 1, total })} · {t(`types.${typeKey}`)}
                  </p>
                ) : null}
              </>
            )}
          </div>
          {showGems ? (
            <span className="flex h-11 shrink-0 items-center gap-1.5 rounded-2xl bg-site-paper-2 px-2.5 font-display text-base font-bold text-site-ink" title={t('gemsTitle')}>
              {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh trong public/site */}
              <img src="/site/icon-gem.webp" alt="" width={28} height={28} className="size-7" />
              <span className="num" aria-live="polite">
                {format.number(aiStatus.data?.balance ?? 0)}
              </span>
              <span className="sr-only">{t('gemsLabel')}</span>
            </span>
          ) : null}
          {/* Bài dẫn chuyện trên điện thoại: thanh 5 chặng cần chỗ, nên nút hình nền xuống hàng tiêu đề của thẻ câu hỏi. */}
          {project ? null : (
            <div className={staged && current ? 'hidden md:block' : undefined}>
              <ScenePicker world={world?.slug ?? null} />
            </div>
          )}
          {project && theory.length > 0 ? (
            <button
              type="button"
              aria-pressed={theoryOpen}
              onClick={() => setTheoryOpen((open) => !open)}
              className={`inline-flex h-12 shrink-0 items-center gap-1.5 rounded-2xl border-2 px-3 font-display text-sm font-bold shadow-[0_3px_0_var(--site-lift)] ${theoryOpen ? 'border-site-orange-edge bg-site-paper-2 text-site-orange-edge' : 'border-site-lift bg-white text-site-ink'} ${FOCUS}`}
            >
              {theoryOpen ? t('theoryHide') : t('theoryShow')}
            </button>
          ) : null}
        </div>
      </header>

      <main
        data-lookup-scope
        // Bài dự án: khung cuộn DỪNG trên thanh nút (margin). Dùng padding thì trình soạn cao hơn khung sẽ tràn qua phần đệm và đáy của nó (nút thêm nhân vật, phông nền) nằm dưới thanh, không cuộn tới được.
        className={
          project
            ? `mx-auto flex min-h-0 w-full flex-1 flex-col overflow-x-hidden overflow-y-auto px-3 pt-2 mb-[var(--action-bar,0px)] sm:px-4 ${showTheory ? 'xl:pr-[436px]' : ''}`
            : `mx-auto w-full flex-1 px-4 pt-5 pb-[calc(var(--action-bar,0px)+2rem)] lg:pt-8 ${hintColumn || wide || current?.type === 'LISTENING' || current?.type === 'PASSAGE' ? 'max-w-[920px] lg:max-w-[1180px]' : 'max-w-[920px]'}`
        }
      >
        {total === 0 ? <p className={`p-5 ${CARD}`}>{t('emptyLesson')}</p> : null}
        {total > 0 && !current ? (
          <LessonComplete
            courseId={courseId}
            lessonTitle={lesson.title ?? ''}
            number={position >= 0 ? position + 1 : null}
            stats={stats}
            // Xem lại bài vừa nộp (không có với đề thi: api không cho xem lại).
            practiceHref={practice}
            reviewHref={lesson.kind === 'EXAM' ? null : reviewPath(courseId, lessonId) + (practice ? `?only=${skill}` : '')}
            next={!practice && position >= 0 ? (lessons.slice(position + 1).find((item) => (item.lesson.activitiesTotal ?? 0) > 0) ?? null) : null}
          />
        ) : null}
        {current ? (
          <div className={project ? 'flex min-h-0 flex-1 flex-col' : hintColumn ? 'lg:grid lg:grid-cols-[minmax(0,1fr)_408px] lg:items-start lg:gap-6' : undefined}>
          <section
            aria-labelledby="activity-title"
            // Bài lập trình thực hành chiếm toàn bộ khung nhìn: bỏ khung thẻ, cột đề bài gập lại phía trên trình soạn.
            className={
              project
                ? 'flex min-h-0 min-w-0 flex-1 flex-col'
                : `min-w-0 px-5 pt-5 pb-6 lg:px-10 lg:pt-8 lg:pb-10 ${SCENE_CARD}`
            }
            style={sceneVars(slug)}
          >
            {project ? (
              <h2 id="activity-title" className="sr-only">
                {current.title}
              </h2>
            ) : (
              // Dưới `lg`: loại bài và nút gợi ý chung một dòng, tên bài được trọn dòng dưới (nút đổi chữ sau câu sai không ép tên bài hẹp lại).
              <div className="mb-5 flex flex-wrap items-center justify-between gap-x-3 gap-y-1 lg:flex-nowrap lg:items-start">
                <p className="min-w-0 flex-1 font-display text-[13px] font-semibold text-site-muted lg:hidden">
                  {t(`types.${typeKey}`)} · {t('question', { n: index + 1, total })}
                </p>
                <div className="flex shrink-0 items-center gap-3 lg:order-last">
                  <span className="num hidden rounded-xl bg-site-paper-2 px-3 py-1.5 font-display text-sm font-bold text-site-text-2 lg:block">
                    {t('question', { n: index + 1, total })}
                  </span>
                  {hintUsable ? <span ref={setHintButtonSlot} className="contents" /> : null}
                  {staged ? (
                    <div className="md:hidden">
                      <ScenePicker world={world?.slug ?? null} />
                    </div>
                  ) : null}
                </div>
                <h2 id="activity-title" className="w-full min-w-0 font-display text-[22px] leading-tight font-bold break-words text-site-ink lg:w-auto lg:text-[28px]">
                  {current.title}
                </h2>
              </div>
            )}
            {/* Thanh đua là anh em của khung trình soạn (section là flex cột): trình soạn `fullHeight` chỉ lấy phần còn lại, không bị đẩy ra ngoài màn. */}
            {project ? <PracticeRaceBar activityId={current.id ?? ''} /> : null}
            <div className={project ? 'min-h-0 flex-1' : undefined}>
              <ActivityRunner
                key={current.id}
                courseId={courseId}
                lessonId={lessonId}
                activity={current}
                isLast={index === total - 1}
                onNext={next}
                onResult={record}
                language={lesson.language}
                hintDock={hintUsable ? { buttonSlot: hintButtonSlot, panelSlot: hintPanelSlot, open: hintOpen, setOpen: setHintOpen } : undefined}
                fullHeight={project}
              />
            </div>
          </section>
          {/* Chỗ của khung gợi ý AI ở máy tính: cột phải khi khung mở, trống khi đóng. Điện thoại dùng tờ trượt từ đáy (`HintToggle`). */}
          {hintUsable ? <aside ref={setHintPanelSlot} className="lg:sticky lg:top-24" /> : null}
          </div>
        ) : null}
      </main>
      {showTheory ? <TheoryPanel items={theory} onClose={() => setTheoryOpen(false)} /> : null}
      {/* Bài kiểm tra không cho tra từ: dịch hộ là làm hộ. */}
      {lesson.kind === 'EXAM' ? null : <SelectionLookup />}
    </div>
  );
}
