'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useQuery } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { useState, type CSSProperties } from 'react';
import { api } from '@/shared/api/http';
import { planetImage, WORLD_MAP_THEME, worldOfCourse, type WorldInfo } from '@/shared/worlds';
import { StatChips } from '../hub/HubTopBar';
import { ArrowLeftIcon, HomeIcon, PlayIcon, Slashes } from '../hub/icons';
import { CARD, FOCUS } from '../hub/styles';
import { CourseLanguageSwitch, CourseLanguageToggle } from '../CourseLanguage';
import { CourseIntro } from '../intro/CourseIntro';
import { CourseWelcome } from '../intro/CourseOverview';
import { introOf, introSeenKey, readIntroSeen, worldFrames, writeIntroSeen } from '../intro/frames';
import { StudentError } from '../StudentError';
import { useStudentMe } from '../useStudentMe';
import { CoursePanel } from './CoursePanel';
import { WorldStage } from './WorldStage';
import { LessonPath } from './LessonPath';
import { RoomsPath } from './rooms/RoomsPath';
import { TrailMap } from './trail/TrailMap';
import { builtinTrail, useCustomWorld } from './rooms/customWorld';
import { sceneOf } from './rooms/scenes';
import { lessonHref, startLabel } from './LessonPreview';
import { BookIcon } from '@/features/activities/story/icons';
import { currentLesson, flattenLessons, isExam, lessonDone, type CourseState, type MapLesson } from './model';
import { reviewPath } from '../review/model';

/**
 * Bản đồ khoá học (Figma V1-03, V1-04 máy tính; V3-08 điện thoại), trả lời "Mình đang ở đâu trong khoá?". Vẽ bằng code kiểu
 * đường học (chủ dự án chọn 28/11, thay cho ảnh bản đồ của Figma): nền phẳng theo màu thế giới, mỗi chặng một thanh màu, các
 * bài uốn lượn trên đường nối với bài đang học nổi bật. Máy tính: cột phải là "Khoá học của em" và xem trước bài
 * đang chọn. Điện thoại: thẻ dưới đáy là bài đang chọn với nút vào bài. API này qua cổng "máy đang học" (như trước), nên
 * lỗi máy khác đang học hay khoá hết hạn đi qua `StudentError`.
 */
export function CourseMap({ courseId }: { courseId: string }) {
  const t = useTranslations('student.map');
  const me = useStudentMe();
  const course = useQuery({
    queryKey: ['student', 'course', courseId],
    queryFn: () => api.get<CourseState>(`/api/student/courses/${courseId}`),
    enabled: me.data != null,
  });

  if (me.isPending || (me.data && course.isPending)) return <PlainFrame><p className="text-site-muted">…</p></PlainFrame>;
  if (!me.data) {
    return (
      <PlainFrame>
        <Link href="/" className={`font-display font-bold text-site-navy underline ${FOCUS}`}>
          {t('signIn')}
        </Link>
      </PlainFrame>
    );
  }
  if (course.isError) {
    return (
      <PlainFrame>
        <StudentError error={course.error} onResolved={() => void course.refetch()} />
      </PlainFrame>
    );
  }
  if (!course.data) return null;
  const studentId = me.data.student?.id;
  const map = <MapView courseId={courseId} course={course.data} />;
  return studentId ? (
    <CourseWelcome key={`${studentId}:${courseId}`} courseId={courseId} course={course.data} studentId={studentId} destination="map">
      {map}
    </CourseWelcome>
  ) : map;
}

function MapView({ courseId, course }: { courseId: string; course: CourseState }) {
  const t = useTranslations('student.map');
  const world = worldOfCourse(course.courseId ?? courseId, course.world);
  const theme = WORLD_MAP_THEME[world.slug];
  const lessons = flattenLessons(course);
  // Thế giới riêng của trung tâm (W2) dùng bản đồ phòng ở MỌI khổ màn hình (kể cả máy tính); không có hay chưa tải được thì cảnh mẫu của thế giới gốc.
  const custom = useCustomWorld(course.customWorld);
  const scene = custom.scene ?? sceneOf(world.slug);
  const ownWorld = custom.scene !== null;
  // Không có thế giới riêng (hay nó là kiểu phòng) thì dùng đường mòn mẫu của thế giới gốc.
  const trail = custom.trail ?? (ownWorld || custom.pending ? null : builtinTrail(world.slug));
  const current = currentLesson(lessons);
  const [picked, setPicked] = useState<string | null>(null);
  const selected = lessons.find((item) => item.lesson.id === picked) ?? current ?? lessons[0] ?? null;
  // Máy tính (bản đồ thế giới): chặng đang xem và trang của nó. Mặc định là chặng của bài đang học.
  const [view, setView] = useState<{ module: number; page: number } | null>(null);
  // Thẻ vào bài trên bản đồ máy tính: mặc định mở ở bài đang học (em thấy ngay nút học tiếp); bấm lại ô đó là đóng.
  const [stagePick, setStagePick] = useState<string | null | undefined>(undefined);
  // Học xong cả khoá thì không còn bài đang học: mở sẵn bài đầu (nút "Ôn lại").
  const stageSelected = stagePick === undefined ? (current?.lesson.id ?? lessons[0]?.lesson.id ?? null) : stagePick;
  const shownModule = view?.module ?? current?.moduleIndex ?? 0;
  const shownTitle = course.modules?.[shownModule]?.title ?? '';

  // Truyện mở đầu (Nhóm 13): CHỈ tự hiện khi khoá có truyện riêng (`course.intro`) và em chưa xem; khoá chưa có thì không chặn màn nào. Nút "Xem lại truyện" ở bảng Khoá học dùng truyện riêng, không có thì
  // truyện chung của thế giới (i18n). Đã xem nhớ ở localStorage; chặn lưu trữ thì nhớ trong phiên (`seenInSession` ở `frames.ts`).
  const tIntro = useTranslations('student.intro.world');
  const locale = useLocale();
  const me = useStudentMe();
  const ownIntro = introOf(course);
  // Chưa có mã em thì CHƯA quyết định hiện truyện (không dựng khoá 'guest' cố định); `introOpen` suy ra từ khoá hiện có, nên khi mã tới thì tự quyết.
  const studentId = me.data?.student?.id ?? null;
  const seenKey = ownIntro && studentId ? introSeenKey(studentId, courseId, ownIntro) : null;
  const [replay, setReplay] = useState(false);
  const [dismissed, setDismissed] = useState(false);
  const introOpen = replay || (seenKey !== null && !dismissed && !readIntroSeen(seenKey));
  const setIntroOpen = (open: boolean) => {
    setReplay(open);
    if (!open) setDismissed(true);
  };
  const introFrames = ownIntro ?? worldFrames(tIntro, world.slug, locale);
  const closeIntro = () => {
    if (seenKey) writeIntroSeen(seenKey);
    setIntroOpen(false);
  };

  return (
    <div
      className="relative isolate min-h-dvh bg-[var(--map-bg)]"
      style={{ '--map-bg': theme.bg, '--map-main': theme.main, '--map-edge': theme.edge, '--map-soft': theme.soft } as CSSProperties}
    >
      {introOpen ? <CourseIntro frames={introFrames} onClose={closeIntro} /> : null}
      <MapTopBar courseId={courseId} course={course} world={world} moduleLabel={t('module', { n: shownModule + 1, title: shownTitle })} />
      {custom.pending ? (
        <p className="px-4 pt-28 text-center text-site-muted">…</p>
      ) : trail ? (
        <>
          {/* Thế giới riêng kiểu đường mòn (Nhóm 13): ảnh lặp dọc, bài đặt theo chấm. Chỉ có bản đồ và thanh vào bài; Hành trang, Ba mẹ làm sau. */}
          <TrailMap course={course} trail={trail} lessons={lessons} currentId={current?.lesson.id ?? null} selectedId={selected?.lesson.id ?? null} onSelect={setPicked} onReplayIntro={() => setIntroOpen(true)} />
        </>
      ) : ownWorld && scene ? (
        <>
          {/* Thế giới riêng: bản đồ phòng ở mọi khổ; máy tính chừa cột phải cho bảng khoá học. */}
          <div className="mx-auto w-full max-w-[1440px] px-4 pb-44 sm:px-7 lg:pt-24 lg:pr-[380px]">
            <RoomsPath scene={scene} lessons={lessons} world={world.slug} courseId={courseId} currentId={current?.lesson.id ?? null} selectedId={selected?.lesson.id ?? null} onSelect={setPicked} />
            <div className="lg:hidden">
              <CoursePanel course={course} lessons={lessons} currentModule={current?.moduleIndex ?? -1} onReplayIntro={() => setIntroOpen(true)} compact />
            </div>
          </div>
          <aside className="fixed right-6 bottom-6 z-20 hidden max-h-[calc(100dvh-8rem)] w-[340px] overflow-y-auto rounded-[calc(24px*var(--tenant-radius-scale,1))] lg:block">
            <CoursePanel course={course} lessons={lessons} currentModule={current?.moduleIndex ?? -1} onPickModule={() => undefined} onReplayIntro={() => setIntroOpen(true)} />
          </aside>
        </>
      ) : (
        <>
          {/* Máy tính (từ lg): bản đồ thế giới như Figma V1-03, một chặng mỗi màn, bảng khoá học ở góc phải dưới. */}
          <div className="hidden lg:block">
            <WorldStage
              courseId={courseId}
              world={world}
              lessons={lessons}
              shownModule={shownModule}
              page={view?.page ?? 0}
              onPage={(page) => setView({ module: shownModule, page })}
              currentId={current?.lesson.id ?? null}
              selectedId={stageSelected}
              onSelect={(id) => setStagePick(stageSelected === id ? null : id)}
            />
            <aside className="fixed right-6 bottom-6 z-20 max-h-[calc(100dvh-8rem)] w-[340px] overflow-y-auto rounded-[calc(24px*var(--tenant-radius-scale,1))]">
              <CoursePanel
                course={course}
                lessons={lessons}
                currentModule={shownModule}
                onPickModule={(module) => {
                  setView({ module, page: 0 });
                  setStagePick(null);
                }}
                onReplayIntro={() => setIntroOpen(true)}
              />
            </aside>
          </div>
          {/* Điện thoại, tablet dọc: đường học dọc. */}
          <div className="mx-auto w-full max-w-[1440px] px-4 pb-44 sm:px-7 lg:hidden">
            {/* Thế giới có gói cảnh (Lâu Đài) dùng bản đồ phòng; thế giới chưa có ảnh phòng dùng đường học (C7). */}
            {scene ? (
              <RoomsPath scene={scene} lessons={lessons} world={world.slug} courseId={courseId} currentId={current?.lesson.id ?? null} selectedId={selected?.lesson.id ?? null} onSelect={setPicked} />
            ) : (
              <LessonPath lessons={lessons} world={world} currentId={current?.lesson.id ?? null} selectedId={selected?.lesson.id ?? null} onSelect={setPicked} />
            )}
            <CoursePanel course={course} lessons={lessons} currentModule={current?.moduleIndex ?? -1} onReplayIntro={() => setIntroOpen(true)} compact />
          </div>
        </>
      )}
      {selected ? <MobileLessonBar courseId={courseId} item={selected} world={world} current={selected === current} always={ownWorld} trail={trail !== null} /> : null}
    </div>
  );
}

/**
 * Thanh trên của bản đồ. Máy tính (V1-03): nút "Thế giới" về trang chủ, bảng tên thế giới ở giữa, chuỗi ngày và XP bên
 * phải. Điện thoại (V3-08): thẻ trắng có nút quay lại, tên khoá và tiến độ.
 */
function MapTopBar({ courseId, course, world, moduleLabel }: { courseId: string; course: CourseState; world: WorldInfo; moduleLabel: string }) {
  const t = useTranslations('student.map');
  const tw = useTranslations('student.worlds');
  const tOverview = useTranslations('student.courseOverview');
  const overviewLink = (
    <Link href={`/courses/${courseId}/overview`} aria-label={tOverview('eyebrow')} title={tOverview('eyebrow')} className={`grid size-12 shrink-0 place-items-center rounded-xl bg-site-paper-2 text-site-ink ${FOCUS}`}>
      <BookIcon size={21} />
    </Link>
  );
  const done = course.lessonsDone ?? 0;
  const total = course.lessonsTotal ?? 0;
  // Khoá nhiều ngôn ngữ (V84): ô đổi "Học bằng" ngay trên bản đồ, chỉ hiện khi khoá có từ hai ngôn ngữ.
  const multi = (course.languages?.length ?? 0) >= 2 && !!course.language;
  return (
    <header className="sticky top-0 z-20 px-3 lg:fixed lg:inset-x-0 pt-[max(env(safe-area-inset-top),0.75rem)] sm:px-7 lg:pt-4">
      <div className="mx-auto hidden max-w-[1440px] items-start justify-between gap-4 lg:flex">
        <Link href="/" className={`flex h-14 items-center gap-2.5 pr-5 pl-2 font-display text-base font-bold text-site-ink ${CARD} ${FOCUS}`}>
          <span className="grid size-10 place-items-center rounded-xl bg-site-navy text-white">
            <HomeIcon size={20} />
          </span>
          {t('worlds')}
        </Link>
        <div className="flex min-w-0 items-center gap-3 rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-site-navy px-6 py-3 text-white shadow-[0_5px_0_var(--site-navy-deep)]">
          <Slashes className="shrink-0 text-site-cyan" />
          <div className="min-w-0">
            <p className="font-display text-[26px] leading-tight font-bold">{tw(world.slug)}</p>
            <h1 className="truncate font-display text-[15px] font-semibold text-site-sky-text">
              {course.title}
              <span className="font-normal"> · {moduleLabel}</span>
            </h1>
          </div>
        </div>
        <div className="flex items-center gap-2 rounded-2xl bg-white/85 p-1.5">
          {overviewLink}
          {multi ? (
            <div className="w-[320px]">
              <CourseLanguageSwitch courseId={course.courseId ?? ''} languages={course.languages ?? []} language={course.language ?? ''} compact />
            </div>
          ) : null}
          <StatChips />
        </div>
      </div>
      <div className={`flex items-center gap-3 px-3 py-3 lg:hidden ${CARD}`}>
        <Link href="/" aria-label={t('back')} className={`grid size-11 shrink-0 place-items-center rounded-xl bg-site-paper-2 text-site-ink ${FOCUS}`}>
          <ArrowLeftIcon size={22} />
        </Link>
        <div className="min-w-0 flex-1">
          <h1 className="truncate font-display text-base font-bold text-site-ink">{course.title}</h1>
          <ProgressBar done={done} total={total} label={t('courseProgress')} trackClass="mt-1.5 h-2.5 bg-site-lift" fillClass="bg-site-cyan-edge" />
          {/* Mục tiêu của hành trình: còn bao nhiêu bài tới đích đến của thế giới (cuối bản đồ). */}
          <p className="mt-1 truncate font-display text-[13px] font-semibold text-[var(--map-main)]">
            {done >= total && total > 0 ? t('goalHeaderReached', { goal: t(`goal.${world.slug}`) }) : t('goalHeader', { count: total - done, goal: t(`goal.${world.slug}`) })}
          </p>
        </div>
        {multi ? <CourseLanguageToggle courseId={course.courseId ?? ''} languages={course.languages ?? []} language={course.language ?? ''} /> : null}
        {overviewLink}
        <span className="num font-display text-[15px] font-bold text-site-ink">
          {done}/{total}
        </span>
      </div>
    </header>
  );
}

/** Thẻ đáy trên điện thoại (V3-08): bài đang chọn, tiến độ bài, nút vào bài. */
function MobileLessonBar({ courseId, item, world, current, always, trail }: { courseId: string; item: MapLesson; world: WorldInfo; current: boolean; always: boolean; trail?: boolean }) {
  const t = useTranslations('student.map');
  const tr = useTranslations('student.review');
  const href = lessonHref(courseId, item);
  // Bài đã xong (không phải đề thi) xem lại được từng bài tập: nút phụ cạnh "Ôn lại" (Nhóm 13, P6).
  const canReview = !isExam(item.lesson) && lessonDone(item.lesson);
  const mainLink = `inline-flex h-12 touch-manipulation items-center justify-center gap-1.5 rounded-2xl bg-site-orange px-3.5 font-display text-[15px] font-bold text-site-night shadow-[0_4px_0_var(--site-orange-edge)] active:translate-y-0.5 active:shadow-[0_2px_0_var(--site-orange-edge)] ${FOCUS}`;
  return (
    <div className={`fixed inset-x-0 bottom-0 z-20 px-3 pb-[max(env(safe-area-inset-bottom),0.75rem)] ${trail ? '' : always ? 'lg:pr-[380px]' : 'lg:hidden'}`}>
      <section aria-label={t('selectedLesson')} className={`mx-auto flex max-w-xl flex-wrap items-center gap-x-3 gap-y-2 px-3 py-3 ${CARD}`}>
        <img src={planetImage(world)} alt="" width={56} height={56} className="hidden size-14 shrink-0 min-[400px]:block" />
        <div className="min-w-0 flex-1">
          <p className="truncate font-display text-[13px] font-semibold text-site-orange-edge">
            {current ? t('learningNow') : t('lessonNumber', { n: item.number })} ·{' '}
            {t('activitiesProgress', { done: item.lesson.activitiesDone ?? 0, total: item.lesson.activitiesTotal ?? 0 })}
          </p>
          <p className="line-clamp-2 font-display text-base leading-snug font-bold text-site-ink">{item.lesson.title}</p>
        </div>
        {canReview ? (
          <div className="flex w-full gap-2">
            <Link
              href={reviewPath(courseId, item.lesson.id ?? '')}
              className={`inline-flex h-12 flex-1 touch-manipulation items-center justify-center gap-1.5 rounded-2xl border-2 border-site-lift bg-white px-3 font-display text-[15px] font-bold text-site-ink shadow-[0_3px_0_var(--site-lift)] ${FOCUS}`}
            >
              <BookIcon size={18} />
              {tr('open')}
            </Link>
            <Link href={href} className={`${mainLink} flex-1`}>
              {startLabel(item, t)}
              <PlayIcon size={14} />
            </Link>
          </div>
        ) : (
          <Link href={href} className={`${mainLink} shrink-0`}>
            {startLabel(item, t)}
            <PlayIcon size={14} />
          </Link>
        )}
      </section>
    </div>
  );
}

/** Khung khi chưa có bản đồ để vẽ (đang tải, chưa đăng nhập, lỗi): thanh gọn về trang chủ trên nền sáng. */
function PlainFrame({ children }: { children: React.ReactNode }) {
  const t = useTranslations('student.map');
  return (
    <div className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 px-4 pt-[max(env(safe-area-inset-top),1rem)]">
      <Link href="/" className={`inline-flex min-h-11 items-center gap-2 self-start font-display font-bold text-site-ink ${FOCUS}`}>
        <ArrowLeftIcon size={20} />
        {t('back')}
      </Link>
      <div className={`p-5 ${CARD}`}>{children}</div>
    </div>
  );
}
