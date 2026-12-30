'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { MathText } from '@/features/activities/MathText';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, type MutableRefObject } from 'react';
import { flushSync } from 'react-dom';
import { ActivityPlayer } from '@/features/activities/ActivityPlayer';
import { parseActivity, parseAnswer, type Answer } from '@/features/activities/types';
import { examPlays, type ListeningPlays } from '@/features/activities/listening/plays';
import { leaveQuestion } from '@/features/activities/pageAudio';
import { ListeningReview } from '@/features/activities/listening/Review';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useLeaveGuard } from '@/shared/useLeaveGuard';
import { findWorld, planetImage, worldOfCourse, type WorldSlug } from '@/shared/worlds';
import { ArrowLeftIcon, CheckIcon, HomeIcon, Slashes } from '../hub/icons';
import { EXAMS_KEY } from '../hub/ExamsScreen';
import { BTN_ORANGE, CARD, FOCUS } from '../hub/styles';
import { flattenLessons, type CourseState } from '../map/model';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { sfx } from '../fx/sfx';
import { useOnline } from '../pwa/pwa';
import { StudentError } from '../StudentError';
import { SceneBackdrop, ScenePicker, useSceneSlug } from '../scene/SceneBackdrop';
import { SCENE_CARD, sceneVars } from '../scene/theme';
import { useStudentMe } from '../useStudentMe';
import { isMaterial } from '@/features/activities/types';
import { answeredParts, partIds, parseResult, parseScale, parseWriting, type ExamActivity, type ExamResult, type ExamScale, type ExamState } from './model';
import { useHeaderHeight } from '../useHeaderHeight';
import { CriteriaList } from './CriteriaList';
import { useEssays } from './essays';
import { WritingConfirm } from './WritingConfirm';
import { isWritingResult, WritingResult } from './WritingResult';
import { WritingRoom } from './WritingRoom';
import { writingOf } from './writingTasks';

/**
 * Phòng thi (Figma V1-15 tới V1-17; plan mục 4.8, api B4b). Ba bước trên cùng một đường dẫn: sảnh (thông tin đề, nút bắt
 * đầu: bắt đầu là lúc giờ chạy nên KHÔNG tự gọi khi mở trang), làm đề, kết quả. `exam/start` vừa bắt đầu vừa mở lại lần đang
 * làm (cùng `deadlineAt`, câu đã lưu còn nguyên), nên tải lại trang giữa lúc thi chỉ cần bấm "Làm tiếp".
 * Sảnh của Figma liệt kê đề của mọi khoá; ở đây là sảnh của một đề (api không có danh sách đề không qua cổng máy đang học).
 */
export function ExamScreen({ courseId, lessonId, initialResult = null }: { courseId: string; lessonId: string; initialResult?: ExamState | null }) {
  const t = useTranslations('student.exam');
  const me = useStudentMe();
  const [state, setState] = useState<ExamState | null>(initialResult);
  // Tên từng câu chỉ có trong đề đang làm; kết quả lúc nộp không kèm, nên giữ lại để danh sách "Từng câu" có tên.
  const [titles, setTitles] = useState<Record<string, string>>({});
  // Đề chia phần chỉ gửi bài của phần hiện tại: gộp tên các phần đã đi qua để danh sách "Từng câu" của kết quả có đủ tên.
  const rememberTitles = (next: ExamState) => {
    if (next.status === 'IN_PROGRESS') {
      const activities = (next.sections ?? []).flatMap((section) => section.activities ?? []);
      const fresh = Object.fromEntries(activities.map((activity) => [activity.id ?? '', activity.title ?? '']));
      setTitles((old) => ({ ...old, ...fresh }));
    }
  };
  const receive = (next: ExamState) => {
    rememberTitles(next);
    setState(next);
  };
  const course = useQuery({
    queryKey: ['student', 'course', courseId],
    queryFn: () => api.get<CourseState>(`/api/student/courses/${courseId}`),
    enabled: me.data != null,
  });
  // Luật của đề (điều kiện đạt, lượt còn lại, giờ chờ, lúc xem đáp án) cho sảnh: cùng nguồn với màn Phòng thi. Lỗi tải thì sảnh vẫn dùng được (server kiểm lại lúc bắt đầu).
  const exams = useQuery({
    queryKey: EXAMS_KEY,
    queryFn: () => api.get<components['schemas']['ExamListItem'][]>('/api/student/exams'),
    enabled: me.data != null,
    staleTime: 0,
  });
  const rules = exams.data?.find((entry) => entry.lessonId === lessonId)?.rules ?? null;
  const inProgress = exams.data?.find((entry) => entry.lessonId === lessonId)?.last?.status === 'IN_PROGRESS';
  const start = useMutation({
    mutationFn: () => api.post<ExamState>(`/api/student/courses/${courseId}/lessons/${lessonId}/exam/start`),
    onSuccess: receive,
  });

  if (me.isPending || (me.data && course.isPending)) return <Frame courseId={courseId}><p className="text-site-muted">…</p></Frame>;
  // Lỗi khác "chưa đăng nhập" (mất mạng, api lỗi): cho thử lại, không bảo em đã đăng nhập đi đăng nhập.
  if (me.isError && !me.data) {
    return (
      <Frame courseId={courseId}>
        <LoadError error={me.error} onRetry={() => void me.refetch()} />
      </Frame>
    );
  }
  if (!me.data) {
    return (
      <Frame courseId={courseId}>
        <Link href="/" className={`font-display font-bold text-site-navy underline ${FOCUS}`}>
          {t('signIn')}
        </Link>
      </Frame>
    );
  }
  if (course.isError) {
    return (
      <Frame courseId={courseId}>
        <StudentError error={course.error} onResolved={() => void course.refetch()} onRetry={() => void course.refetch()} />
      </Frame>
    );
  }
  const world = worldOfCourse(course.data?.courseId ?? courseId, course.data?.world);
  const scene = course.data ? world.slug : null;
  if (state?.status === 'IN_PROGRESS') return <ExamTake courseId={courseId} scene={scene} initial={state} onDone={receive} onView={rememberTitles} />;
  const lessons = course.data ? flattenLessons(course.data) : [];
  const item = lessons.find((entry) => entry.lesson.id === lessonId);
  // Kết quả lúc nộp không kèm tên đề: lấy từ sườn khoá.
  if (state) {
    return (
      <ExamResultView
        courseId={courseId}
        scene={scene}
        state={state}
        title={state.lessonTitle ?? item?.lesson.title ?? ''}
        titles={titles}
        onRetake={() => start.mutate()}
        retaking={start.isPending}
        retakeError={start.isError ? <StudentError error={start.error} onResolved={() => start.reset()} /> : null}
      />
    );
  }
  const questions = (item?.lesson.activities ?? []).filter((activity) => !isMaterial(activity.type)).length;
  return (
    <Frame courseId={courseId} scene={scene}>
      <div className="flex flex-col items-center gap-4 text-center">
        <img src={planetImage(world)} alt="" width={200} height={200} className="w-40" />
        <div>
          <p className="font-display text-[15px] font-semibold text-site-muted">{course.data?.title}</p>
          <h1 className="font-display text-[28px] leading-tight font-bold text-site-ink">{item?.lesson.title ?? t('title')}</h1>
        </div>
        <ul className="flex flex-wrap justify-center gap-2 font-display text-[15px] font-semibold text-site-text-2">
          <li className="rounded-xl bg-site-paper-2 px-3 py-1.5">{t('minutes', { n: item?.lesson.timeLimitMinutes ?? 0 })}</li>
          <li className="rounded-xl bg-site-paper-2 px-3 py-1.5">{t('questions', { n: rules?.drawAll != null ? Math.min(rules.drawAll, questions || rules.drawAll) : questions })}</li>
        </ul>
        <ul className="w-full list-disc rounded-2xl bg-site-orange-soft py-3 pr-4 pl-8 text-left text-[15px] text-site-orange-ink">
          <li>{t('rule1')}</li>
          <li>{t('rule2')}</li>
          {rules?.passMode === 'CORRECT_COUNT' && rules.passCount != null ? <li>{t('intro.passCount', { n: rules.passCount })}</li> : rules?.passScore != null ? <li>{t('intro.passPercent', { n: rules.passScore })}</li> : null}
          {rules ? <li>{rules.maxAttempts != null ? t('intro.attemptsLeft', { n: rules.attemptsLeft ?? rules.maxAttempts, max: rules.maxAttempts }) : t('intro.attemptsUnlimited')}</li> : null}
          {rules && (rules.waitHours ?? 0) > 0 ? <li>{t('intro.wait', { n: rules.waitHours ?? 0 })}</li> : null}
          <li>{t(`intro.answers.${rules?.showAnswers === 'AFTER_PASS' || rules?.showAnswers === 'AFTER_LAST_ATTEMPT' || rules?.showAnswers === 'NEVER' ? rules.showAnswers : rules ? 'AFTER_SUBMIT' : 'DEFAULT'}`)}</li>
        </ul>
        {!inProgress && rules?.lockedReason ? <p role="status" className="w-full rounded-xl bg-site-paper-2 p-3 text-[15px] text-site-text-2">{rules.lockedReason}</p> : null}
        {start.isError ? <StudentError error={start.error} onResolved={() => start.reset()} /> : null}
        <button type="button" disabled={start.isPending || (!inProgress && rules?.lockedCode != null)} aria-busy={start.isPending} onClick={() => start.mutate()} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
          {t(inProgress ? 'keepGoing' : 'start')}
        </button>
      </div>
    </Frame>
  );
}

/** Khung sảnh và các trạng thái chờ, lỗi: nút về bản đồ, thẻ trắng giữa màn hình. */
function Frame({ courseId, scene = null, children }: { courseId: string; scene?: WorldSlug | null; children: React.ReactNode }) {
  const t = useTranslations('student.exam');
  const slug = useSceneSlug(scene);
  return (
    <div style={sceneVars(slug)} className="relative isolate mx-auto flex min-h-dvh max-w-xl flex-col gap-5 px-4 pt-[max(env(safe-area-inset-top),1rem)] pb-10">
      <SceneBackdrop world={scene} />
      <Link href={`/courses/${courseId}`} className={`inline-flex min-h-12 items-center gap-2 self-start rounded-2xl bg-white px-4 font-display font-bold text-site-ink ${FOCUS}`}>
        <ArrowLeftIcon size={20} />
        {t('toMap')}
      </Link>
      <div className={`p-6 ${SCENE_CARD}`}>{children}</div>
    </div>
  );
}

const SAVE_DELAY = 700;

/**
 * Làm đề (V1-16): thanh trên navy (tên đề, các phần, đồng hồ), máy tính 2 cột (tài liệu của phần bên trái, câu hỏi bên phải),
 * thanh dưới có ô số từng câu và nút nộp. Mỗi câu trả lời đủ định dạng được lưu nháp sau 0,7 giây không gõ (api chỉ nhận câu
 * trả lời đủ; không chấm, không trả gì). Đồng hồ căn theo `serverNow` của api, hết giờ thì tự nộp (api cũng tự nộp lười khi
 * quá hạn, nên máy tắt giữa chừng vẫn có kết quả).
 */
function ExamTake({ courseId, scene, initial, onDone, onView }: { courseId: string; scene: WorldSlug | null; initial: ExamState; onDone: (state: ExamState) => void; onView: (state: ExamState) => void }) {
  const t = useTranslations('student.exam');
  const errorText = useErrorMessage();
  const router = useRouter();
  const queryClient = useQueryClient();
  const online = useOnline();
  // Đề chia phần (B25): `view` đổi theo từng phần (api chỉ gửi bài của phần hiện tại); đề thường thì `view` luôn là `initial`.
  const [view, setView] = useState(initial);
  const attemptId = view.attemptId ?? '';
  const sections = view.sections ?? [];
  const plan = view.plan ?? null;
  const currentIndex = view.currentSection ?? 0;
  const currentSlot = plan ? plan[currentIndex] : null;
  const isLastSection = !plan || currentIndex >= plan.length - 1;
  const [sectionIndex, setSectionIndex] = useState(0);
  // Mỗi màn một câu (chủ dự án 30/12): câu đang mở của từng phần, chưa mở câu nào thì là câu đầu phần.
  const [opened, setOpened] = useState<Record<number, string>>({});
  const slug = useSceneSlug(scene);
  const chips = useRef<HTMLOListElement>(null);
  // Lượt nghe đã tính từ lúc mở màn này; máy chủ cũng gửi số của nó trong `plays`, lấy số lớn hơn.
  const [heard, setHeard] = useState<Record<string, number>>({});
  const listeningOf = (activityId: string) =>
    examPlays(attemptId, activityId, Math.max(heard[activityId] ?? 0, view.plays?.[activityId] ?? 0), (used) =>
      setHeard((old) => ({ ...old, [activityId]: Math.max(old[activityId] ?? 0, used) })),
    );
  // Đánh dấu câu để xem lại (Figma V1-16): chỉ của riêng em trên màn này, không lưu và không ảnh hưởng điểm.
  const [flagged, setFlagged] = useState<ReadonlySet<string>>(new Set());
  const toggleFlag = (id: string) =>
    setFlagged((old) => {
      const next = new Set(old);
      if (!next.delete(id)) next.add(id);
      return next;
    });
  const [answered, setAnswered] = useState<Set<string>>(() => new Set(Object.keys(initial.answers ?? {})));
  // Bài đọc, bài nghe có nhiều câu nhỏ: api coi là đã lưu ngay từ câu nhỏ đầu tiên, nên phải tự nhớ câu nhỏ nào đã trả lời để không báo "xong" khi còn trống.
  const [partsDone, setPartsDone] = useState<Record<string, string[]>>(() => partsOf(initial));
  const [confirming, setConfirming] = useState<'submit' | 'next' | null>(null);
  const essays = useEssays(initial);
  const { note: noteEssay, merge: mergeEssays, saved: essaySaved } = essays;
  const timers = useRef(new Map<string, ReturnType<typeof setTimeout>>());
  // Câu chờ gửi theo bài: câu trả lời để lưu nháp, null để xoá nháp (em bỏ hết lựa chọn, xoá trắng bài viết).
  const pending = useRef(new Map<string, Answer | null>());
  // Lượt gửi đang bay: nộp bài chờ chúng xong, nếu không lệnh nộp có thể tới api trước câu cuối.
  const inflight = useRef(new Set<Promise<unknown>>());
  // Bài có thể đang có nháp ở api (đã lưu, hoặc lượt lưu đang bay): chỉ những bài này mới cần lệnh xoá.
  const stored = useRef(new Set(Object.keys(initial.answers ?? {})));
  // Đã có kết quả (nộp xong, hoặc hết giờ api nộp thay): không gửi gì thêm.
  const finished = useRef(false);
  // Phần thực hành (K5c phần B): hàm "lưu nốt dự án" của từng bài dự án đang hiện. Dự án lưu bằng endpoint riêng của bài (không qua `save` ở trên) và server chấm từ dự án ĐÃ LƯU, nên đề phải
  // chờ chúng trước khi sang phần kế hay nộp.
  const projectFlushes = useRef(new Map<string, MutableRefObject<(() => Promise<void>) | null>>());
  const markProjectWorked = useCallback((activityId: string) => setAnswered((old) => (old.has(activityId) ? old : new Set(old).add(activityId))), []);
  // Đang nộp: câu đổi lúc này chỉ nằm chờ, vòng gửi của lệnh nộp gửi nốt (không bắn lưu nháp sau khi đã nộp).
  const submitting = useRef(false);
  // `onDone` của cha đổi mỗi lần render; giữ bản mới nhất để `save` ổn định (hàm dọn lúc unmount dùng nó).
  const onDoneRef = useRef(onDone);
  useEffect(() => {
    onDoneRef.current = (state) => onDone(essays.keep(state));
  });
  const [saveError, setSaveError] = useState<unknown>(null);
  const [saveStatus, setSaveStatus] = useState<'saved' | 'saving' | 'unsaved'>('saved');
  const [confirmExit, setConfirmExit] = useState(false);
  const [headerRef, headerStyle] = useHeaderHeight();

  const updateSaveStatus = useCallback(() => {
    setSaveStatus(timers.current.size || inflight.current.size ? 'saving' : pending.current.size ? 'unsaved' : 'saved');
  }, []);

  const finish = useCallback((state: ExamState) => {
    // Tiếng hoàn thành một lần (nộp tay, hết giờ tự nộp, hay thấy đề đã nộp ở lần đọc lại giữa chừng).
    if (!finished.current) sfx.complete();
    finished.current = true;
    timers.current.forEach((timer) => clearTimeout(timer));
    timers.current.clear();
    onDoneRef.current(state);
  }, []);

  /** Trạng thái mới từ api (sang phần kế, hết giờ phần): đổi phần đang hiện, nhớ câu đã lưu; đã nộp thì ra kết quả. */
  const adopt = useCallback(
    (state: ExamState) => {
      if (state.status !== 'IN_PROGRESS') {
        finish(state);
        return;
      }
      Object.keys(state.answers ?? {}).forEach((id) => stored.current.add(id));
      mergeEssays(state);
      setAnswered((old) => new Set([...old, ...Object.keys(state.answers ?? {})]));
      setPartsDone((old) => ({ ...partsOf(state), ...old }));
      setSectionIndex(0);
      onView(state);
      setView(state);
    },
    [finish, mergeEssays, onView],
  );

  /** Gửi câu đang chờ của một bài. Trả lỗi (câu nằm chờ lại để lần sau gửi tiếp) hoặc null. Không bao giờ ném. */
  const save = useCallback(
    (activityId: string): Promise<unknown> => {
      timers.current.delete(activityId);
      if (finished.current || !pending.current.has(activityId)) return Promise.resolve(null);
      const answer = pending.current.get(activityId) ?? null;
      pending.current.delete(activityId);
      const path = `/api/student/exams/${attemptId}/answers/${activityId}`;
      const run = async (): Promise<unknown> => {
        try {
          if (answer) {
            stored.current.add(activityId);
            // Body là `{ answer }` (`ExamController.AnswerRequest`), như lần nộp bài thường bọc câu trả lời trong `answer`.
            await api.put<void>(path, { answer });
          } else {
            await api.del<void>(path);
            stored.current.delete(activityId);
          }
          setAnswered((old) => {
            const next = new Set(old);
            if (answer) next.add(activityId);
            else next.delete(activityId);
            return next;
          });
          setSaveError(null);
          essaySaved();
          return null;
        } catch (error) {
          // Hết giờ hay đã nộp (tab khác): api đã chấm, đọc kết quả.
          if (isApiError(error, 'EXAM_TIME_UP') || isApiError(error, 'EXAM_SUBMITTED')) {
            try {
              finish(await api.get<ExamState>(`/api/student/exams/${attemptId}`));
              return null;
            } catch (readError) {
              setSaveError(readError);
              return readError;
            }
          }
          // Lỗi mạng: câu nằm chờ lại (trừ khi em đã đổi câu khác) để lần đổi sau hay lúc nộp gửi tiếp.
          if (!pending.current.has(activityId)) pending.current.set(activityId, answer);
          setSaveError(error);
          return error;
        }
      };
      const promise = run();
      inflight.current.add(promise);
      void promise.finally(() => {
        inflight.current.delete(promise);
        updateSaveStatus();
      });
      return promise;
    },
    [attemptId, essaySaved, finish, updateSaveStatus],
  );

  const schedule = (activityId: string) => {
    const old = timers.current.get(activityId);
    if (old) clearTimeout(old);
    timers.current.set(activityId, setTimeout(() => void save(activityId), SAVE_DELAY));
  };

  const change = (activityId: string, answer: Answer | null) => {
    if (finished.current) return;
    noteEssay(activityId, answer);
    setPartsDone((old) => ({ ...old, [activityId]: answeredParts(answer) }));
    const old = timers.current.get(activityId);
    if (old) clearTimeout(old);
    timers.current.delete(activityId);
    // Chưa đủ định dạng mà api chưa có nháp nào của bài này: không có gì để xoá.
    if (!answer && !stored.current.has(activityId)) {
      pending.current.delete(activityId);
      updateSaveStatus();
      return;
    }
    pending.current.set(activityId, answer);
    if (!submitting.current) schedule(activityId);
    updateSaveStatus();
  };

  useLeaveGuard(true, t('leaveWarning'), () => {
    pending.current.forEach((_, id) => {
      clearTimeout(timers.current.get(id));
      void save(id);
    });
  }, () => !finished.current);

  // Rời trang giữa lúc thi (nút Back, chuyển trang): dừng hẹn giờ và gửi ngay các câu đang chờ, không để mất.
  useEffect(() => {
    const timerMap = timers.current;
    const waiting = pending.current;
    return () => {
      timerMap.forEach((timer) => clearTimeout(timer));
      timerMap.clear();
      if (!finished.current) waiting.forEach((_, id) => void save(id));
    };
  }, [save]);

  /** Chờ lượt đang bay và gửi nốt câu đang chờ. Còn câu nào không gửi được thì ném lỗi (không nộp, không sang phần kế). false: đã có kết quả giữa chừng. */
  const flush = async (): Promise<boolean> => {
    submitting.current = true;
    timers.current.forEach((timer) => clearTimeout(timer));
    timers.current.clear();
    for (const ref of projectFlushes.current.values()) await ref.current?.();
    while (pending.current.size > 0 || inflight.current.size > 0) {
      const results = await Promise.all([...inflight.current, ...[...pending.current.keys()].map((id) => save(id))]);
      if (finished.current) return false;
      const failed = results.find((result) => result != null);
      if (failed) throw failed;
    }
    return !finished.current;
  };

  const submit = useMutation({
    mutationFn: async (): Promise<ExamState | null> => {
      // Nộp chấm theo câu đã lưu: chờ lượt đang bay và gửi nốt câu đang chờ (kể cả câu em vừa đổi trong lúc chờ). Còn câu nào
      // không gửi được thì KHÔNG nộp: báo lỗi để em thử lại khi có mạng, không mất câu cuối mà không ai biết.
      if (!(await flush())) return null;
      return api.post<ExamState>(`/api/student/exams/${attemptId}/submit`);
    },
    onSuccess: (state) => {
      void queryClient.invalidateQueries({ queryKey: ['student', 'course', courseId], refetchType: 'none' });
      void queryClient.invalidateQueries({ queryKey: ['student', 'home'] });
      void queryClient.invalidateQueries({ queryKey: ['student', 'progress'] });
      void queryClient.invalidateQueries({ queryKey: ['student', 'quests'] });
      void queryClient.invalidateQueries({ queryKey: ['student', 'history'] });
      void queryClient.invalidateQueries({ queryKey: ['student', 'notifications'] });
      void queryClient.invalidateQueries({ queryKey: ['student', 'exams'] });
      if (state) finish(state);
    },
    onError: () => {
      // Nộp lỗi: câu đổi trong lúc chờ quay lại lưu nháp như thường.
      pending.current.forEach((_, id) => schedule(id));
    },
    onSettled: () => {
      submitting.current = false;
    },
  });

  // Đề chia phần: nộp phần này (lưu nốt câu đang chờ) rồi sang phần kế. Phần hết giờ thì api tự khoá, hàm này không cần gọi.
  const nextSection = useMutation({
    mutationFn: async (): Promise<ExamState | null> => ((await flush()) ? api.post<ExamState>(`/api/student/exams/${attemptId}/sections/next`) : null),
    onSuccess: (state) => {
      // Sang phần kế (đề đã nộp thì `adopt` ra kết quả và có tiếng hoàn thành riêng).
      if (state?.status === 'IN_PROGRESS') sfx.done();
      if (state) adopt(state);
    },
    onError: () => {
      pending.current.forEach((_, id) => schedule(id));
    },
    onSettled: () => {
      submitting.current = false;
    },
  });

  // Đề chia phần: đồng hồ là của phần hiện tại; phần cuối (và đề thường) hết giờ thì tự nộp.
  const left = useCountdown(currentSlot?.endsAt ?? view.deadlineAt, view.serverNow);
  const autoSubmitted = useRef(false);
  const advancedFor = useRef<string | null>(null);
  const [advancing, setAdvancing] = useState(false);
  // Vòng đọc lại trạng thái chỉ dừng khi rời màn hình; render lại (mutation đổi object) không được ngắt nó.
  const unmounted = useRef(false);
  useEffect(() => {
    unmounted.current = false;
    return () => {
      unmounted.current = true;
    };
  }, []);
  const latest = useRef({ submit: submit.mutate, adopt });
  useLayoutEffect(() => {
    latest.current = { submit: submit.mutate, adopt };
  });
  useEffect(() => {
    if (left !== 0) return;
    if (isLastSection) {
      if (!autoSubmitted.current) {
        autoSubmitted.current = true;
        latest.current.submit();
      }
      return;
    }
    // Hết giờ một phần giữa đề: api đã sang phần kế (suy từ giờ). Đọc lại trạng thái; đồng hồ máy lệch vài giây thì thử lại.
    const key = currentSlot?.endsAt ?? '';
    if (advancedFor.current === key) return;
    advancedFor.current = key;
    setAdvancing(true);
    void (async () => {
      for (let attempt = 0; attempt < 8 && !unmounted.current; attempt++) {
        try {
          const state = await api.get<ExamState>(`/api/student/exams/${attemptId}`);
          if (state.status !== 'IN_PROGRESS' || (state.currentSection ?? 0) !== currentIndex) {
            if (!unmounted.current) latest.current.adopt(state);
            break;
          }
        } catch {
          // mất mạng: thử lại ở vòng sau
        }
        await new Promise((resolve) => setTimeout(resolve, 1500));
      }
      if (!unmounted.current) setAdvancing(false);
    })();
  }, [left, isLastSection, currentSlot, currentIndex, attemptId]);

  const questions = sections.flatMap((section, index) => (section.activities ?? []).filter((activity) => !isMaterial(activity.type)).map((activity) => ({ activity, section: index })));
  // Đồng hồ vẽ lại màn mỗi giây: chỉ đọc nội dung bài khi đề hay phần đổi.
  const partsById = useMemo(() => new Map((view.sections ?? []).flatMap((section) => section.activities ?? []).map((activity) => [activity.id ?? '', partIds(activity)])), [view]);
  /** Tiến độ một bài: số câu nhỏ đã làm trên tổng. Bài không có câu nhỏ tính là một câu. */
  const progressOf = (activity: ExamActivity): Progress => {
    const id = activity.id ?? '';
    const parts = partsById.get(id) ?? [];
    if (parts.length === 0) return { done: answered.has(id) ? 1 : 0, total: 1, firstBlank: null };
    const blank = parts.filter((part) => !partsDone[id]?.includes(part));
    return { done: parts.length - blank.length, total: parts.length, firstBlank: blank[0] ?? null };
  };
  const progress = questions.map((question) => progressOf(question.activity));
  const inSection = questions.flatMap((question, index) => (question.section === sectionIndex ? [index] : []));
  /** Câu đang hiện, -1 khi phần chỉ có tài liệu. */
  const current = inSection.find((index) => questions[index]?.activity.id === opened[sectionIndex]) ?? inSection[0] ?? -1;
  const nextQuestion = current >= 0 ? current + 1 : questions.findIndex((question) => question.section > sectionIndex);
  const previousQuestion = current >= 0 ? current - 1 : questions.filter((question) => question.section < sectionIndex).length - 1;
  const openSection = (index: number) => {
    if (index !== sectionIndex) leaveQuestion();
    setSectionIndex(index);
  };
  // Đề nhiều câu: ô số của câu đang mở luôn nằm trong tầm nhìn của hàng ô số.
  useEffect(() => {
    chips.current?.querySelector('[aria-current]')?.scrollIntoView({ block: 'nearest', inline: 'center' });
  }, [current]);
  const unanswered = progress.reduce((sum, item) => sum + item.total - item.done, 0);
  /** Tới một bài; có `part` thì tới đúng câu nhỏ đó (câu nằm ở tab đang ẩn trên điện thoại thì dừng ở đầu bài). */
  const goTo = (index: number, part: string | null = null) => {
    const question = questions[index];
    if (!question) return;
    if (index !== current) leaveQuestion();
    flushSync(() => {
      setSectionIndex(question.section);
      setOpened((old) => ({ ...old, [question.section]: question.activity.id ?? '' }));
    });
    const article = document.getElementById(`q-${question.activity.id ?? ''}`);
    const small = part ? article?.querySelector<HTMLElement>(`[data-question="${CSS.escape(part)}"]`) : null;
    const target = small && small.getClientRects().length > 0 ? small : article;
    target?.focus({ preventScroll: true });
    target?.scrollIntoView({ block: target === small ? 'center' : 'start' });
  };
  const goToFirstBlank = () => {
    const index = progress.findIndex((item) => item.done < item.total);
    if (index >= 0) goTo(index, progress[index]?.firstBlank ?? null);
  };
  const sectionName = (index: number) => sections[index]?.name || t('sectionDefault', { n: index + 1 });
  const writing = writingOf(questions, essays.text);
  // Đề (hay phần đang làm) chỉ có bài viết: phòng viết hai cột thay cho danh sách câu.
  if (writing.whole) {
    return (
      <WritingRoom
        key={currentIndex}
        title={initial.lessonTitle ?? ''}
        tasks={writing.tasks}
        bandScored={view.scoreScale === 'IELTS_BAND'}
        plan={plan}
        currentIndex={currentIndex}
        essays={essays}
        onChange={change}
        sections={sections}
        renderMaterial={(activity, active) => <MaterialItem key={activity.id} activity={activity} active={active} seen={answered.has(activity.id ?? '')} onSeen={(id) => change(id, {})} />}
        timer={<Timer seconds={left} compact />}
        seconds={left}
        status={online ? saveStatus : 'offline'}
        isLastSection={isLastSection}
        online={online}
        busy={submit.isPending || nextSection.isPending || advancing}
        advancing={advancing}
        error={saveError || submit.isError || nextSection.isError ? errorText(submit.error ?? nextSection.error ?? saveError) : null}
        onSubmit={() => (isLastSection ? submit.mutate() : nextSection.mutate())}
        onLeave={() => router.replace(`/courses/${courseId}`)}
      />
    );
  }

  return (
    <div className="relative isolate flex min-h-dvh flex-col" style={{ ...headerStyle, ...sceneVars(slug) }}>
      <SceneBackdrop world={scene} />
      <header ref={headerRef} className="sticky top-0 z-20 bg-site-navy pt-[env(safe-area-inset-top)] text-white">
        <div className="mx-auto flex w-full max-w-[1440px] flex-wrap items-center gap-3 px-4 py-3 sm:px-7">
          <div className="min-w-0 flex-1">
            <h1 className="truncate font-display text-lg font-bold lg:text-xl">{initial.lessonTitle}</h1>
            <p className="truncate text-sm text-site-sky-text">{advancing ? t('sectionEnded') : sectionName(sectionIndex)}</p>
          </div>
          <Timer seconds={left} />
          <ScenePicker world={scene} tone="dark" />
          {plan ? (
            <ol aria-label={t('planLabel')} className="-mx-1 flex w-full gap-2 overflow-x-auto px-1 pb-1 lg:w-auto">
              {plan.map((slot, index) => (
                <li
                  key={slot.name}
                  aria-current={index === currentIndex ? 'step' : undefined}
                  className={`flex h-11 shrink-0 items-center rounded-xl border-2 px-4 font-display text-[15px] font-bold ${
                    index === currentIndex ? 'border-white bg-white text-site-navy' : slot.status === 'DONE' ? 'border-white/20 text-white/60' : 'border-white/30 text-white'
                  }`}
                >
                  {slot.name}
                  <span className="sr-only">{` (${t(slot.status === 'DONE' ? 'sectionDone' : slot.status === 'CURRENT' ? 'sectionCurrent' : 'sectionUpcoming')})`}</span>
                </li>
              ))}
            </ol>
          ) : sections.length > 1 ? (
            <nav aria-label={t('sections')} className="-mx-1 flex w-full gap-2 overflow-x-auto px-1 pb-1 lg:order-none lg:w-auto">
              {sections.map((entry, index) => (
                <button
                  key={entry.name ?? index}
                  type="button"
                  aria-current={index === sectionIndex ? 'step' : undefined}
                  onClick={() => openSection(index)}
                  className={`h-11 shrink-0 touch-manipulation rounded-xl border-2 px-4 font-display text-[15px] font-bold ${FOCUS} ${
                    index === sectionIndex ? 'border-white bg-white text-site-navy' : 'border-white/30 text-white'
                  }`}
                >
                  {sectionName(index)}
                </button>
              ))}
            </nav>
          ) : null}
        </div>
      </header>

      <main className="mx-auto w-full max-w-[1440px] flex-1 px-4 pt-5 pb-[calc(var(--action-bar,0px)+2rem)] sm:px-7">
        {/* Mọi phần, mọi câu đều mount, chỗ không chọn chỉ bị ẩn: player giữ state nhập của nó, nên tháo ra rồi mount lại sẽ hiện câu
            trả lời cũ của lúc mở đề (và tài liệu gửi lại "đã xem") thay vì câu em vừa làm. */}
        {sections.map((entry, index) => {
          const materials = (entry.activities ?? []).filter((activity) => isMaterial(activity.type));
          const items = (entry.activities ?? []).filter((activity) => !isMaterial(activity.type));
          const active = index === sectionIndex;
          return (
            // Hai cột trên màn rộng (plan mục 4.10): tài liệu của phần (đoạn đọc, thẻ từ) bên trái, câu hỏi bên phải.
            <div key={`section-${index}`} hidden={!active} className="grid grid-cols-1 gap-5 lg:grid-cols-2">
              {materials.length > 0 ? (
                <section aria-label={t('material')} className={`flex flex-col gap-5 self-start p-5 lg:sticky lg:top-28 lg:min-h-[calc(100dvh-9rem)] lg:max-h-[calc(100dvh-9rem)] lg:overflow-y-auto lg:p-7 ${SCENE_CARD}`}>
                  {materials.map((activity) => (
                    <MaterialItem key={activity.id} activity={activity} active={active} seen={answered.has(activity.id ?? '')} onSeen={(id) => change(id, {})} />
                  ))}
                </section>
              ) : null}
              <section aria-label={t('questionsLabel')} className={`flex flex-col gap-4 ${materials.length > 0 ? '' : 'lg:col-span-2 lg:mx-auto lg:w-full ' + (items.some((activity) => (partsById.get(activity.id ?? '') ?? []).length > 0) ? 'lg:max-w-[1180px]' : 'lg:max-w-[880px]')}`}>
                {items.map((activity) => {
                  const number = questions.findIndex((question) => question.activity.id === activity.id) + 1;
                  return <Question key={activity.id} number={number} shown={number - 1 === current} world={slug} courseId={courseId} activity={activity} initial={view} saved={answered.has(activity.id ?? '')} progress={progressOf(activity)} flagged={flagged.has(activity.id ?? '')} onFlag={toggleFlag} onChange={change} projectFlushes={projectFlushes} onProjectWorked={markProjectWorked} listening={activity.type === 'LISTENING' ? listeningOf(activity.id ?? '') : undefined} />;
                })}
                {items.length === 0 ? <p className={`p-5 text-site-muted ${SCENE_CARD}`}>{t('noQuestions')}</p> : null}
              </section>
            </div>
          );
        })}
      </main>

      <ExamBar>
        <div className="order-1 flex min-w-[200px] flex-1 items-center justify-between gap-3 text-white lg:contents">
          <p role="status" className="text-sm lg:order-2">
            {t(!online ? 'answerSave.offline' : saveStatus === 'saved' && answered.size === 0 ? 'answerSave.auto' : `answerSave.${saveStatus}`)}
          </p>
          <button
            type="button"
            disabled={submit.isPending || nextSection.isPending || advancing}
            onClick={() => setConfirmExit(true)}
            className={`min-h-11 shrink-0 rounded-xl border border-white/40 lg:order-3 px-3 font-display text-sm font-bold disabled:opacity-60 ${FOCUS}`}
          >
            {t('leave')}
          </button>
        </div>
        <nav aria-label={t('questionsLabel')} className="order-3 flex min-w-0 basis-full items-center gap-2 lg:order-1 lg:flex-1 lg:basis-0">
          <button type="button" disabled={previousQuestion < 0} aria-label={t('previous')} title={t('previous')} onClick={() => goTo(previousQuestion)} className={`${STEP} size-12 px-0`}>
            <ArrowLeftIcon size={22} />
          </button>
          <ol ref={chips} className="flex min-w-0 flex-1 gap-1.5 overflow-x-auto px-1 py-1.5 lg:flex-initial">
            {questions.map((question, index) => {
              const id = question.activity.id ?? '';
              const { done: count, total } = progress[index]!;
              const done = count === total;
              const state = done ? t('saved') : count > 0 ? t('partsDone', { done: count, total }) : t('notAnswered');
              return (
                <li key={id}>
                  <a
                    href={`#q-${id}`}
                    aria-current={index === current ? 'true' : undefined}
                    // Nhảy tới câu nhưng không thêm mục lịch sử, để nút Back vẫn hỏi trước khi thoát đề.
                    onClick={(event) => {
                      if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
                      event.preventDefault();
                      goTo(index);
                    }}
                    aria-label={t('jump', { n: index + 1, state: `${state}${flagged.has(id) ? `, ${t('flagged')}` : ''}` })}
                    className={`num relative flex h-11 min-w-11 shrink-0 flex-col items-center justify-center rounded-lg border-2 px-1 font-display text-sm leading-none font-bold ${FOCUS} ${
                      done ? 'border-site-cyan bg-site-cyan text-site-night' : count > 0 ? 'border-site-cyan text-white' : 'border-white/30 text-white'
                    } ${index === current ? 'ring-3 ring-white' : ''}`}
                  >
                    {index + 1}
                    {total > 1 ? <span className="mt-1 text-xs leading-none font-semibold">{`${count}/${total}`}</span> : null}
                    {flagged.has(id) ? <span aria-hidden="true" className="absolute -top-1 -right-1 size-3 rounded-full border-2 border-site-navy bg-site-orange" /> : null}
                  </a>
                </li>
              );
            })}
          </ol>
          {nextQuestion > 0 && nextQuestion < questions.length ? (
            <button type="button" onClick={() => goTo(nextQuestion)} className={`${STEP} h-12 px-4`}>
              {t('next')}
              <ArrowLeftIcon size={20} className="rotate-180" />
            </button>
          ) : null}
        </nav>
        <button
          type="button"
          disabled={submit.isPending || nextSection.isPending || advancing || !online}
          onClick={() => (isLastSection ? (unanswered > 0 || writing.short.length > 0 ? setConfirming('submit') : submit.mutate()) : setConfirming('next'))}
          className={`${writing.short.length > 0 ? 'h-12 rounded-2xl border-2 border-white/40 px-6 font-display font-bold text-white' : `${BTN_ORANGE} h-12 px-6 text-base`} order-2 lg:order-4 disabled:opacity-60`}
        >
          {online ? t(isLastSection ? 'submit' : 'nextSection') : t('waitingNetwork')}
        </button>
        {saveError || submit.isError || nextSection.isError ? (
          <div className="order-last w-full">
            <ErrorNotice error={submit.error ?? nextSection.error ?? saveError} />
          </div>
        ) : null}
        {confirming && writing.short.length > 0 ? (
          <WritingConfirm
            short={writing.short}
            otherBlank={unanswered - writing.short.filter((task) => !answered.has(task.id)).length}
            last={confirming === 'submit'}
            seconds={left}
            onKeep={(section) => {
              setConfirming(null);
              setSectionIndex(section);
              setOpened((old) => ({ ...old, [section]: writing.short[0]?.id ?? '' }));
            }}
            onConfirm={() => { setConfirming(null); if (confirming === 'next') nextSection.mutate(); else submit.mutate(); }}
          />
        ) : confirming ? (
          <div role="alertdialog" aria-labelledby="confirm-title" className="w-full order-last rounded-2xl bg-white p-4 text-site-ink">
            <p id="confirm-title" className="font-display text-lg font-bold">
              {confirming === 'next' ? t('nextSectionTitle') : t('confirmTitle', { n: unanswered })}
            </p>
            <p className="mt-1 text-[15px] text-site-text-2">{confirming === 'next' ? (unanswered > 0 ? t('nextSectionText', { n: unanswered }) : t('nextSectionNoBlank')) : t('confirmText')}</p>
            <div className="mt-3 flex gap-3">
              <button type="button" autoFocus onClick={() => { setConfirming(null); goToFirstBlank(); }} className={`h-12 flex-1 touch-manipulation rounded-2xl border-2 border-site-lift font-display font-bold ${FOCUS}`}>
                {confirming === 'next' ? t('stay') : t('keepGoing')}
              </button>
              <button
                type="button"
                onClick={() => {
                  const mode = confirming;
                  setConfirming(null);
                  if (mode === 'next') nextSection.mutate();
                  else submit.mutate();
                }}
                className={`h-12 flex-1 touch-manipulation rounded-2xl bg-site-orange font-display font-bold text-site-night ${FOCUS}`}
              >
                {confirming === 'next' ? t('goNext') : t('submitAnyway')}
              </button>
            </div>
          </div>
        ) : null}
      </ExamBar>
      {confirmExit ? (
        <ConfirmDialog
          title={t('leaveTitle')}
          confirmLabel={t('leaveConfirm')}
          cancelLabel={t('keepGoing')}
          pending={false}
          onConfirm={() => router.replace(`/courses/${courseId}`)}
          onCancel={() => setConfirmExit(false)}
        >
          <p>{t('leaveWarning')}</p>
        </ConfirmDialog>
      ) : null}
    </div>
  );
}

/** Nút sang câu trước, câu sau ở thanh dưới. */
const STEP = `inline-flex shrink-0 touch-manipulation items-center justify-center gap-2 rounded-2xl bg-white font-display text-base font-bold whitespace-nowrap text-site-navy disabled:opacity-40 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-white`;

type Progress = { done: number; total: number; firstBlank: string | null };

/** Câu nhỏ đã trả lời của mọi bài trong nháp api gửi về. */
const partsOf = (state: ExamState): Record<string, string[]> => Object.fromEntries(Object.entries(state.answers ?? {}).map(([id, answer]) => [id, answeredParts(answer)]));

function Question({
  number,
  shown,
  world,
  courseId,
  activity,
  initial,
  saved,
  progress,
  flagged,
  onFlag,
  onChange,
  projectFlushes,
  onProjectWorked,
  listening,
}: {
  number: number;
  /** Câu đang mở. Câu khác vẫn mount nhưng ẩn, để giữ câu trả lời đang nhập. */
  shown: boolean;
  /** Cảnh đang hiện: hành tinh ở đầu thẻ, null thì không có. */
  world: WorldSlug | null;
  courseId: string;
  activity: ExamActivity;
  initial: ExamState;
  saved: boolean;
  progress: Progress;
  flagged: boolean;
  onFlag: (id: string) => void;
  onChange: (id: string, answer: Answer | null) => void;
  projectFlushes: MutableRefObject<Map<string, MutableRefObject<(() => Promise<void>) | null>>>;
  onProjectWorked: (id: string) => void;
  listening?: ListeningPlays;
}) {
  const t = useTranslations('student.exam');
  const parsed = parseActivity(activity.type, activity.content);
  const id = activity.id ?? '';
  const isProject = activity.type === 'APP_BUILDER' || activity.type === 'BLOCK_STAGE' || activity.type === 'BLOCK_JR';
  const flushRef = useRef<(() => Promise<void>) | null>(null);
  useEffect(() => {
    if (!isProject) return;
    const map = projectFlushes.current;
    map.set(id, flushRef);
    return () => {
      map.delete(id);
    };
  }, [id, isProject, projectFlushes]);
  const planet = world ? findWorld(world) : undefined;
  return (
    // Không `overflow-hidden`: thanh nghe và đoạn văn dính bên trong cần cuộn theo trang.
    <article id={`q-${id}`} hidden={!shown} tabIndex={-1} aria-labelledby={`q-${id}-title`} className={`scroll-mt-[calc(var(--lesson-header,0px)+1rem)] outline-none ${SCENE_CARD}`}>
      <div className="flex items-center gap-3 rounded-t-[calc(17px*var(--tenant-radius-scale,1))] bg-[var(--scene-soft,transparent)] px-4 py-3 lg:px-6">
        {planet ? <img src={planetImage(planet)} alt="" width={56} height={56} decoding="async" className="-my-1 size-12 shrink-0 object-contain lg:size-14" /> : null}
        <span className={`num grid size-9 shrink-0 place-items-center rounded-lg font-display text-sm font-bold ${progress.done === progress.total ? 'bg-site-cyan text-site-night' : world ? 'bg-[var(--scene-edge)] text-white' : 'bg-site-paper-2 text-site-text-2'}`}>{number}</span>
        <div className="min-w-0 flex-1">
          <h2 id={`q-${id}-title`} className="font-display text-lg leading-snug font-bold text-site-ink">
            {activity.title}
          </h2>
          <p className="text-sm text-site-text-2">
            {t('points', { n: activity.points ?? 0 })}
            {progress.done < progress.total && progress.total > 1 ? ` · ${t('partsDone', { done: progress.done, total: progress.total })}` : saved ? ` · ${t('saved')}` : ''}
          </p>
        </div>
        <button
          type="button"
          aria-pressed={flagged}
          aria-label={t('flag')}
          title={t('flag')}
          onClick={() => onFlag(id)}
          className={`grid size-11 shrink-0 touch-manipulation place-items-center rounded-xl border-2 ${FOCUS} ${flagged ? 'border-site-orange bg-site-orange-soft text-site-orange-ink' : 'border-site-lift bg-white text-site-muted'}`}
        >
          <FlagIcon filled={flagged} />
        </button>
      </div>
      <div className="p-5 lg:p-6">
      {parsed && isProject ? (
        // Bài dự án (K5c phần B): trình soạn thật, tự lưu ở endpoint dự án của bài; không có câu trả lời nháp để gửi (server chấm từ dự án đã lưu).
        <ActivityPlayer activity={parsed} initial={null} onChange={() => onProjectWorked(id)} project={{ courseId, activityId: id, flushRef }} />
      ) : parsed ? <ActivityPlayer activity={parsed} initial={parseAnswer(initial.answers?.[id])} onChange={(answer) => onChange(id, answer)} speaking={{ courseId, activityId: id, examAttemptId: initial.attemptId }} listening={listening} /> : <Notice tone="error">{t('unsupported')}</Notice>}
      </div>
    </article>
  );
}

/** Tài liệu (đoạn đọc, thẻ từ): lưu `{}` khi đã hiện, để bài học thi tính là xong khi mọi bài đã trả lời (AGENTS.md mục "Làm bài thi"). */
function MaterialItem({ activity, active, seen, onSeen }: { activity: ExamActivity; active: boolean; seen: boolean; onSeen: (id: string) => void }) {
  const parsed = parseActivity(activity.type, activity.content);
  const id = activity.id ?? '';
  const isContent = activity.type === 'CONTENT';
  // Gửi "đã xem" đúng một lần cho mỗi tài liệu: component không bị tháo khi đổi phần, nên ref này sống suốt lần thi.
  const sent = useRef(seen);
  const markSeen = () => {
    if (sent.current) return;
    sent.current = true;
    onSeen(id);
  };
  // Đoạn đọc tính là đã xem khi phần của nó hiện (không phải lúc mount: mọi phần mount ngay khi mở đề).
  useEffect(() => {
    if (active && isContent && !sent.current) {
      sent.current = true;
      onSeen(id);
    }
  }, [active, isContent, id, onSeen]);
  return (
    <div>
      <h2 className="mb-3 font-display text-xl font-bold text-site-ink">{activity.title}</h2>
      {parsed ? <ActivityPlayer activity={parsed} initial={null} onChange={(answer) => (answer ? markSeen() : undefined)} /> : null}
    </div>
  );
}

/** Thanh dưới navy (V1-16), ghim đáy, đặt `--action-bar` như thanh nộp của màn làm bài. */
function ExamBar({ children }: { children: React.ReactNode }) {
  const bar = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const node = bar.current;
    if (!node) return;
    const root = document.documentElement.style;
    const observer = new ResizeObserver(() => root.setProperty('--action-bar', `${node.offsetHeight}px`));
    observer.observe(node);
    return () => {
      observer.disconnect();
      root.removeProperty('--action-bar');
    };
  }, []);
  return (
    <div ref={bar} className="fixed inset-x-0 bottom-0 z-20 max-h-[60dvh] overflow-y-auto bg-site-night px-3 pt-3 pb-[max(env(safe-area-inset-bottom),0.75rem)] sm:px-7">
      <div className="mx-auto flex w-full max-w-[1440px] flex-wrap items-center gap-3">{children}</div>
    </div>
  );
}

/** Số giây còn lại tới `deadlineAt`, căn theo đồng hồ server (`serverNow` lúc api trả). null lúc render ở server. */
function useCountdown(deadlineAt: string | undefined, serverNow: string | undefined): number | null {
  const [left, setLeft] = useState<number | null>(null);
  useEffect(() => {
    if (!deadlineAt) return;
    // Độ lệch giữa đồng hồ máy và server, đo một lần lúc mở đề.
    const skew = serverNow ? new Date(serverNow).getTime() - Date.now() : 0;
    const deadline = new Date(deadlineAt).getTime();
    const tick = () => setLeft(Math.max(0, Math.ceil((deadline - (Date.now() + skew)) / 1000)));
    tick();
    const timer = setInterval(tick, 1000);
    return () => clearInterval(timer);
  }, [deadlineAt, serverNow]);
  return left;
}

/** `compact`: điện thoại chỉ hiện số (nhãn vẫn có trong `aria-label`), nhường chỗ cho các ô câu của phòng viết. */
function Timer({ seconds, compact = false }: { seconds: number | null; compact?: boolean }) {
  const t = useTranslations('student.exam');
  if (seconds === null) return null;
  const low = seconds <= 300;
  const text = `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
  return (
    <div role="timer" aria-label={t('timeLeft', { time: text })} className={`flex items-center gap-2 rounded-2xl px-4 py-2 ${low ? 'bg-site-orange text-site-night' : 'bg-white text-site-ink'}`}>
      <span className={`text-sm font-semibold ${compact ? 'hidden lg:inline' : ''}`}>{t('left')}</span>
      <span aria-hidden="true" className="num font-display text-2xl font-bold">
        {text}
      </span>
    </div>
  );
}

/** Kết quả đề (V1-17): điểm cả đề, điểm từng phần (bài viết chờ giáo viên chấm), từng câu đúng sai và lời giải; thi lại. */
function ExamResultView({
  courseId,
  scene,
  state,
  title,
  titles,
  onRetake,
  retaking,
  retakeError,
}: {
  courseId: string;
  scene: WorldSlug | null;
  state: ExamState;
  title: string;
  titles: Record<string, string>;
  onRetake: () => void;
  retaking: boolean;
  /** Lỗi khi thi lại (hết lượt, máy khác đang học, khoá hết hạn): phải hiện, nếu không nút chỉ sáng lại mà không nói gì. */
  retakeError: React.ReactNode;
}) {
  const t = useTranslations('student.exam');
  const format = useFormatter();
  const result: ExamResult | null = parseResult(state.result);
  const scale: ExamScale | null = parseScale(state.scale);
  const grades = parseWriting(state.writing);
  const verdict = state.verdict ?? null;
  const slug = useSceneSlug(scene);
  if (!result) return <Frame courseId={courseId}><p>{t('noResult')}</p></Frame>;
  if (isWritingResult(result, verdict)) {
    return <WritingResult courseId={courseId} state={state} result={result} scale={scale} grades={grades} title={title} titles={titles} retaking={retaking} onRetake={onRetake} retakeError={retakeError} />;
  }
  const percent = result.pointsPossible > 0 ? Math.round((result.pointsEarned / result.pointsPossible) * 100) : null;
  const sectionName = (name: string, index: number) => name || t('sectionDefault', { n: index + 1 });
  // Bài viết chờ chấm theo phần: chỉ đếm WRITING đã làm. `ungradedAnswers` của api còn tính cả tài liệu đã xem (CONTENT `{}`).
  const hasPendingWriting = result.items.some((item) => item.type === 'WRITING' && item.answered);
  const writingPending = (name: string) => result.items.filter((item) => item.type === 'WRITING' && item.answered && (item.section ?? '') === name).length;

  return (
    <div style={sceneVars(slug)} className="relative isolate mx-auto flex min-h-dvh w-full max-w-[1200px] flex-col gap-5 px-4 pt-[max(env(safe-area-inset-top),1rem)] pb-10 sm:px-7">
      <SceneBackdrop world={scene} />
      <div className="flex flex-wrap items-center justify-between gap-3">
        <Link href={`/courses/${courseId}`} className={`flex h-12 items-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-4 font-display font-bold text-site-ink shadow-[0_3px_0_var(--site-lift)] ${FOCUS}`}>
          <HomeIcon size={20} />
          {t('toMap')}
        </Link>
        {verdict?.attemptsLeft === 0 ? (
          <p className="rounded-2xl bg-white px-4 py-2.5 font-display text-[15px] font-semibold text-site-text-2">{t('verdict.noAttemptsLeft')}</p>
        ) : verdict?.retakeAt ? (
          <p className="rounded-2xl bg-white px-4 py-2.5 font-display text-[15px] font-semibold text-site-text-2">{t('verdict.retakeAt', { date: format.dateTime(new Date(verdict.retakeAt), { dateStyle: 'medium', timeStyle: 'short' }) })}</p>
        ) : (
          <button type="button" disabled={retaking} onClick={onRetake} className={`${BTN_ORANGE} h-12 px-5 text-base disabled:opacity-60`}>
            {t('retake')}
          </button>
        )}
      </div>
      {retakeError ? <div className={`p-5 ${SCENE_CARD}`}>{retakeError}</div> : null}
      <div className="flex items-center gap-3 rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-site-navy px-6 py-4 text-white shadow-[0_5px_0_var(--site-navy-deep)]">
        <Slashes className="shrink-0 text-site-cyan" />
        <div className="min-w-0">
          <h1 className="font-display text-2xl leading-tight font-bold">{t('resultTitle', { title })}</h1>
          {state.autoSubmitted ? <p className="text-sm text-site-sky-text">{t('autoSubmitted')}</p> : null}
        </div>
      </div>
      {verdict ? (
        <section aria-labelledby="verdict-title" className={`flex flex-col gap-1 p-5 ${CARD} ${verdict.passed ? 'border-site-green' : ''}`}>
          <h2 id="verdict-title" className={`font-display text-2xl font-bold ${verdict.passed ? 'text-pill-positive-ink' : 'text-site-ink'}`}>
            {verdict.passed ? <CheckIcon size={20} className="mr-2 inline" /> : null}
            {t(verdict.passed ? 'verdict.passed' : 'verdict.failed')}
          </h2>
          <p className="num text-[15px] text-site-text-2">
            {verdict.passMode === 'CORRECT_COUNT'
              ? t('verdict.needCorrect', { need: verdict.passCount ?? 0, got: verdict.correctCount ?? 0, total: verdict.gradableCount ?? 0 })
              : t('verdict.needPercent', { need: verdict.passScore ?? 0, got: Math.round(verdict.percent ?? 0) })}
          </p>
          {verdict.maxAttempts != null ? <p className="num text-[15px] text-site-text-2">{t('verdict.attempts', { used: verdict.attemptsUsed ?? 0, max: verdict.maxAttempts })}</p> : null}
        </section>
      ) : null}
      {scale ? <ScaleCard scale={scale} /> : null}
      <div className="grid grid-cols-1 gap-5 lg:grid-cols-[minmax(0,380px)_minmax(0,1fr)]">
        <section aria-labelledby="score-title" className={`p-6 ${SCENE_CARD}`}>
          <h2 id="score-title" className="sr-only">
            {t('score')}
          </h2>
          <div className="mx-auto grid size-40 place-items-center rounded-[calc(32px*var(--tenant-radius-scale,1))] border-[6px] border-site-reward bg-site-navy text-white">
            <p className="text-center">
              <span className="num block font-display text-5xl font-bold">{result.weighted ? Math.round(result.weighted.percent) : result.pointsEarned}</span>
              <span className="num block text-sm text-site-sky-text">{result.weighted ? t('outOf100') : t('ofPoints', { total: result.pointsPossible })}</span>
            </p>
          </div>
          {percent !== null ? <p className="mt-3 text-center font-display text-lg font-bold text-site-ink">{t('percent', { n: percent })}</p> : null}
          {result.weighted ? (
            <ul aria-label={t('weightedTitle')} className="mt-3 flex flex-col gap-1 text-center text-[15px] text-site-text-2">
              <li>{t('weightedTheory', { weight: 100 - result.weighted.practicalWeight, n: Math.round(result.weighted.theoryPercent) })}</li>
              <li>{t('weightedPractical', { weight: result.weighted.practicalWeight, n: Math.round(result.weighted.practicalPercent) })}</li>
            </ul>
          ) : null}
          {/* Lời khen chỉ khi không còn bài viết chờ chấm: điểm chưa tính bài đó, khen hay nhắc cố gắng lúc này có thể sai. */}
          {percent !== null && !hasPendingWriting ? (
            <p className="text-center font-display text-base font-bold text-site-text-2">{t(percent >= 80 ? 'praise.great' : percent >= 50 ? 'praise.good' : 'praise.keep')}</p>
          ) : null}
          <ul className="mt-5 flex flex-col gap-3">
            {result.sections.map((entry, index) => (
              <li key={entry.name || index} className="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-3 gap-y-1">
                <span className="font-display font-bold text-site-ink">{sectionName(entry.name, index)}</span>
                <span className="num font-display text-[15px] font-bold text-site-text-2">
                  {entry.pointsPossible > 0 ? `${entry.pointsEarned}/${entry.pointsPossible}` : writingPending(entry.name) > 0 ? t('waitingTeacher') : '—'}
                </span>
                {entry.pointsPossible > 0 ? (
                  <div className="col-span-2">
                    <ProgressBar done={entry.pointsEarned} total={entry.pointsPossible} label={sectionName(entry.name, index)} trackClass="h-3 bg-site-lift" fillClass="bg-site-green" />
                  </div>
                ) : null}
                {writingPending(entry.name) > 0 && entry.pointsPossible > 0 ? <p className="col-span-2 text-sm text-site-muted">{t('writingPending', { n: writingPending(entry.name) })}</p> : null}
              </li>
            ))}
          </ul>
          {result.xpGained > 0 || result.streak !== null ? (
            <p className="num mt-5 rounded-xl bg-site-reward-soft px-4 py-3 text-[15px] font-semibold text-site-orange-ink">
              {[result.xpGained > 0 ? t('xp', { n: format.number(result.xpGained) }) : null, result.streak !== null ? t('streak', { n: result.streak }) : null].filter(Boolean).join(' · ')}
            </p>
          ) : null}
        </section>
        <section aria-labelledby="review-title" className={`p-6 ${SCENE_CARD}`}>
          <h2 id="review-title" className="font-display text-xl font-bold text-site-ink">
            {t('review')}
          </h2>
          {verdict && verdict.answersShown === false ? <p role="status" className="mt-4 rounded-xl bg-site-paper-2 p-4 text-[15px] text-site-text-2">{t('verdict.answersHidden')}</p> : null}
          <ol className={`mt-4 flex flex-col gap-2 ${verdict && verdict.answersShown === false ? 'hidden' : ''}`}>
            {result.items
              .filter((item) => !isMaterial(item.type))
              .map((item, index) => {
                const status = !item.graded ? (item.answered ? 'waiting' : 'blank') : !item.answered ? 'blank' : item.correct ? 'right' : item.fraction > 0 ? 'partial' : 'wrong';
                const tone =
                  status === 'right' ? 'bg-pill-positive-bg text-pill-positive-ink' : status === 'wrong' || status === 'blank' ? 'bg-pill-negative-bg text-pill-negative-ink' : status === 'partial' ? 'bg-site-orange-soft text-site-orange-ink' : 'bg-site-reward-soft text-site-orange-ink';
                return (
                  <li key={item.id} className="rounded-xl border-2 border-site-lift px-4 py-3">
                    <div className="flex items-center gap-3">
                      <span className="num grid size-8 shrink-0 place-items-center rounded-lg bg-site-paper-2 font-display text-sm font-bold">{index + 1}</span>
                      <span className="min-w-0 flex-1 truncate font-display text-[15px] font-semibold text-site-ink">{titles[item.id] ?? ''}</span>
                      <span className={`shrink-0 rounded-lg px-2.5 py-1 font-display text-[13px] font-bold ${tone}`}>
                        {status === 'right' ? <CheckIcon size={12} className="mr-1 inline" /> : null}
                        {t(`status.${status}`)}
                      </span>
                      {item.graded ? (
                        <span className="num shrink-0 font-display text-sm font-bold text-site-text-2">
                          {item.pointsEarned}/{item.pointsPossible}
                        </span>
                      ) : null}
                    </div>
                    {item.explanation && item.answered ? <p className="mt-2 text-[15px] whitespace-pre-line text-site-text"><MathText text={item.explanation} /></p> : null}
                    {item.type === 'LISTENING' && !(verdict && verdict.answersShown === false) ? <ListeningReview audioUrl={item.audioUrl} script={item.script} /> : null}
                    {item.teacher ? (
                      <div className="mt-2 rounded-xl bg-site-paper-2 px-3 py-2 text-[15px] text-site-text">
                        <p className="num font-display font-bold text-site-ink">{t('teacherScore', { score: item.teacher.score })}</p>
                        {item.teacher.comment ? (
                          <>
                            <p className="mt-1 text-sm font-semibold text-site-muted">{t('teacherComment')}</p>
                            <p className="whitespace-pre-line">{item.teacher.comment}</p>
                          </>
                        ) : null}
                      </div>
                    ) : null}
                    {grades.filter((grade) => grade.activityId === item.id).map((grade) => (
                      <div key={grade.activityId} className="mt-2 rounded-xl bg-site-paper-2 px-3 py-2 text-[15px] text-site-text">
                        <p className="num font-display font-bold text-site-ink">{t('teacherScore', { score: grade.score })}</p>
                        {grade.criteria.length > 0 ? <CriteriaList criteria={grade.criteria} /> : null}
                        {grade.comment ? (
                          <>
                            <p className="mt-1 text-sm font-semibold text-site-muted">{t('teacherComment')}</p>
                            <p>{grade.comment}</p>
                          </>
                        ) : null}
                      </div>
                    ))}
                  </li>
                );
              })}
          </ol>
        </section>
      </div>
    </div>
  );
}

/**
 * Điểm thang của đề IELTS hay TOEIC (B25): band hay điểm tổng ở trên, điểm từng kỹ năng thành thanh ngang bên dưới (chữ và thanh cùng nói một con số: không chỉ bằng màu).
 * Chưa có điểm tổng vì còn bài viết chờ giáo viên chấm thì nói rõ, không hiện số suy đoán.
 */
function ScaleCard({ scale }: { scale: ExamScale }) {
  const t = useTranslations('student.exam');
  const max = scale.max ?? (scale.kind === 'IELTS_BAND' ? 9 : 495);
  const scored = scale.sections.filter((section) => section.score !== null || section.pending);
  return (
    <section aria-labelledby="scale-title" className={`grid gap-5 p-6 sm:grid-cols-[minmax(0,260px)_minmax(0,1fr)] ${SCENE_CARD}`}>
      <div className="flex flex-col items-center justify-center rounded-[calc(24px*var(--tenant-radius-scale,1))] bg-site-navy px-6 py-5 text-center text-white">
        <h2 id="scale-title" className="font-display text-sm font-semibold text-site-sky-text">
          {t(scale.kind === 'IELTS_BAND' ? 'bandTitle' : scale.kind === 'TOEIC_RAW' ? 'rawTitle' : 'scaledTitle')}
        </h2>
        {scale.overall !== null ? (
          <p className="num font-display text-6xl leading-none font-bold">{scale.max === null ? scale.overall : `${scale.overall}/${scale.max}`}</p>
        ) : (
          <p className="mt-2 font-display text-lg font-bold">{t('scalePending')}</p>
        )}
        {scale.pendingWriting ? <p className="mt-2 text-sm text-site-sky-text">{t('writingPendingNote')}</p> : null}
      </div>
      <div>
        <h3 className="font-display text-base font-bold text-site-ink">{t('skills')}</h3>
        <ul className="mt-3 flex flex-col gap-3">
          {scored.map((section, index) => (
            <li key={section.name || index} className="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-3 gap-y-1">
              <span className="font-display font-bold text-site-ink">{section.name || t('sectionDefault', { n: index + 1 })}</span>
              <span className="num font-display text-[15px] font-bold text-site-text-2">{section.pending ? t('pendingSkill') : section.score}</span>
              {!section.pending && section.score !== null ? (
                <div className="col-span-2">
                  <ProgressBar done={section.score} total={section.max ?? max} label={section.name} trackClass="h-3 bg-site-lift" fillClass="bg-site-green" />
                </div>
              ) : null}
            </li>
          ))}
        </ul>
      </div>
    </section>
  );
}

function FlagIcon({ filled }: { filled: boolean }) {
  return (
    <svg width="20" height="20" viewBox="0 0 24 24" fill={filled ? 'currentColor' : 'none'} stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d="M4 22V4M4 4h12l-2 4 2 4H4" />
    </svg>
  );
}
