'use client';

import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useSearchParams } from 'next/navigation';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useEffect, useId, useMemo, useRef, useState, useSyncExternalStore, type CSSProperties, type ReactNode } from 'react';
import { parseActivity } from '@/features/activities/types';
import { api, isApiError } from '@/shared/api/http';
import { listAttempts } from '../../offline/store';
import { onAttemptsSent, usePendingAttempts } from '../../offline/sync';
import { useOfflineStudentId } from '../../offline/useOfflineStudent';
import { lessonKey } from '../LessonScreen';
import { StudentError } from '../StudentError';
import { useHeaderHeight } from '../useHeaderHeight';
import { useStudentMe } from '../useStudentMe';
import { ChevronRightIcon, MapIcon } from '../hub/icons';
import { CARD, FOCUS } from '../hub/styles';
import { flattenLessons, type CourseState } from '../map/model';
import { CloseShape, PendingIcon, StarShape } from './icons';
import { countStatuses, fingerprint, scoreOf, starsOf, statusOf, type LessonReview, type ReviewStatus } from './model';
import { SelectionLookup } from '../lookup/SelectionLookup';
import { ReviewDetail } from './ReviewDetail';
import { StatusChip } from './StatusChip';
import type { components } from '@/shared/api/schema';

type LessonView = components['schemas']['LessonView'];

/** Khoá cache của bản xem lại một bài (đổi sau mỗi lần nộp, nên không giữ lâu). */
export const reviewKey = (courseId: string, lessonId: string) => ['student', 'review', courseId, lessonId] as const;

const WIDE = '(min-width: 768px)';
const subscribeWide = (listener: () => void) => {
  const media = window.matchMedia(WIDE);
  media.addEventListener('change', listener);
  return () => media.removeEventListener('change', listener);
};
/** Từ 768 px (máy tính bảng, máy tính): chi tiết nằm ở cột phải. Dưới đó là bottom sheet. */
function useWide(): boolean {
  return useSyncExternalStore(subscribeWide, () => window.matchMedia(WIDE).matches, () => false);
}

/** Khung chi tiết ở màn rộng cuộn riêng: phần dính bên trong tính từ mép khung, không phải từ dưới thanh trên của trang. */
const OWN_SCROLL = { '--lesson-header': '0px' } as CSSProperties;
/** Khay chi tiết ở điện thoại cũng cuộn riêng, chừa nút đóng nằm ở góc trên. */
const SHEET_SCROLL = { '--lesson-header': '2.75rem' } as CSSProperties;
const ORDER: ReviewStatus[] = ['right', 'partial', 'wrong', 'seen', 'todo'];

/**
 * Xem lại bài làm (Nhóm 13, P6): danh sách bài tập của một bài học với trạng thái (đúng, một phần, sai, đã xem, chưa làm) và số sao của
 * bài; bấm một bài tập mở chi tiết: câu trả lời của em ở chế độ chỉ xem kèm đáp án và lời giải, nút "Làm lại". Phản hồi lấy từ lần nộp GẦN
 * NHẤT (`GET .../review`); nội dung đề lấy từ bài học (cùng cache với màn làm bài). Đề thi không xem lại được (api 404 `REVIEW_NOT_AVAILABLE`).
 */
export function LessonReviewScreen({ courseId, lessonId }: { courseId: string; lessonId: string }) {
  const t = useTranslations('student.review');
  const tl = useTranslations('student.learn');
  const me = useStudentMe();
  const queryClient = useQueryClient();
  const studentId = useOfflineStudentId();
  const wide = useWide();
  const signedIn = me.data != null;

  const review = useQuery({
    queryKey: reviewKey(courseId, lessonId),
    queryFn: () => api.get<LessonReview>(`/api/student/courses/${courseId}/lessons/${lessonId}/review`),
    enabled: signedIn,
    // Luôn lấy bản mới khi mở màn (em vừa nộp xong): kết quả cũ trong cache chỉ để khỏi nháy trống.
    staleTime: 0,
    refetchOnWindowFocus: false,
    retry: (count, error) => !isApiError(error) && count < 1,
  });
  // Nội dung đề (đã bỏ đáp án): cùng khoá với màn làm bài, nên đi từ đó sang thì có sẵn.
  const lesson = useQuery({
    queryKey: lessonKey(courseId, lessonId),
    queryFn: () => api.get<LessonView>(`/api/student/courses/${courseId}/lessons/${lessonId}`),
    enabled: signedIn,
    staleTime: 30 * 60_000,
    refetchOnWindowFocus: false,
  });
  // Sườn khoá: sao của bài (`score`) và tên khoá.
  const course = useQuery({ queryKey: ['student', 'course', courseId], queryFn: () => api.get<CourseState>(`/api/student/courses/${courseId}`), enabled: signedIn });

  // Lần nộp còn chờ mạng (hàng đợi ngoại tuyến): ghi "đang chờ gửi". Gửi xong thì lấy lại bản xem lại.
  const pendingCount = usePendingAttempts();
  const [pendingIds, setPendingIds] = useState<ReadonlySet<string>>(new Set());
  useEffect(() => {
    if (!studentId) return;
    let alive = true;
    void listAttempts(studentId).then((list) => {
      if (alive) setPendingIds(new Set(list.filter((attempt) => attempt.courseId === courseId).map((attempt) => attempt.activityId)));
    });
    return () => {
      alive = false;
    };
  }, [studentId, courseId, pendingCount]);
  useEffect(() => onAttemptsSent(() => void queryClient.invalidateQueries({ queryKey: reviewKey(courseId, lessonId) })), [queryClient, courseId, lessonId]);

  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [headerRef, headerStyle] = useHeaderHeight();
  // Vượt 768px khi sheet đang mở: sheet bị gỡ (cleanup của nó đóng hộp thoại), bỏ luôn bài đã chọn để cột phải quay về bài đầu thay vì giữ bài của sheet.
  const wasWide = useRef(wide);
  useEffect(() => {
    if (wide && !wasWide.current) setSelectedId(null);
    wasWide.current = wide;
  }, [wide]);
  const triggers = useRef(new Map<string, HTMLButtonElement>());
  const detailId = useId();

  const only = useSearchParams().get('only');
  const items = useMemo(() => {
    const rows = review.data?.activities ?? [];
    if (!only || !['LISTENING', 'SPEAKING', 'READING', 'WRITING'].includes(only)) return rows;
    const ids = new Set(lesson.data?.activities?.filter((a) => a.skill === only).map((a) => a.id));
    return rows.filter((row) => ids.has(row.activityId));
  }, [review.data, lesson.data, only]);
  const counts = countStatuses(items);
  const lessonState = course.data ? flattenLessons(course.data).find((entry) => entry.lesson.id === lessonId) : undefined;
  const stars = starsOf(scoreOf(lessonState?.lesson));
  const title = review.data?.title || lessonState?.lesson.title || lesson.data?.title || '';
  // Máy rộng luôn có một bài đang xem (bài đầu tiên nếu em chưa chọn); điện thoại chỉ mở sheet khi em bấm.
  const activeId = selectedId ?? (wide ? (items[0]?.activityId ?? null) : null);
  const active = items.find((item) => item.activityId === activeId) ?? null;
  const activeView = active ? lesson.data?.activities?.find((activity) => activity.id === active.activityId) : undefined;
  const parsed = activeView ? parseActivity(activeView.type, activeView.content) : null;

  const detail = active ? (
    <ReviewDetail
      // Player đọc `initial` lúc mount: dấu vân của bài làm và phản hồi vào key để làm lại / lấy lại dữ liệu thì dựng lại ô nhập.
      key={`${active.activityId}:${fingerprint([active.answer, active.feedback])}`}
      courseId={courseId}
      lessonId={lessonId}
      item={active}
      activity={parsed}
      pending={pendingIds.has(active.activityId)}
      titleId={detailId}
    />
  ) : null;

  const closeSheet = () => {
    const id = selectedId;
    setSelectedId(null);
    // Trả focus về nút đã mở sheet (hộp thoại gốc cũng tự trả, nhưng chỗ này chắc chắn dù nút được dựng lại).
    if (id) triggers.current.get(id)?.focus();
  };

  let body: ReactNode;
  if (me.isPending) body = <p className="text-site-muted">…</p>;
  else if (!signedIn) {
    body = (
      <Link href="/" className={`font-display font-bold text-site-navy underline ${FOCUS}`}>
        {tl('signIn')}
      </Link>
    );
  } else if (review.isError && !review.data) {
    body = isApiError(review.error, 'REVIEW_NOT_AVAILABLE') ? (
      <p className={`p-5 ${CARD}`}>{t('unavailable')}</p>
    ) : (
      <div className={`p-5 ${CARD}`}>
        <StudentError error={review.error} onResolved={() => void review.refetch()} onRetry={() => void review.refetch()} />
      </div>
    );
  } else if (only && lesson.isError && !lesson.data) body = <div className={`p-5 ${CARD}`}><StudentError error={lesson.error} onResolved={() => void lesson.refetch()} onRetry={() => void lesson.refetch()} /></div>;
  else if (review.isPending || (only && !lesson.data)) body = <p className="text-site-muted">…</p>;
  else if (items.length === 0) body = <p className={`p-5 ${CARD}`}>{t('empty')}</p>;
  else {
    body = (
      <>
        <ul aria-label={t('counts')} className="mb-4 flex flex-wrap gap-2">
          {ORDER.filter((status) => counts[status] > 0).map((status) => (
            <li key={status}>
              <StatusChip status={status} count={counts[status]} />
            </li>
          ))}
        </ul>
        <div className="md:grid md:grid-cols-[minmax(0,5fr)_minmax(0,6fr)] md:items-start md:gap-6">
          <ol aria-label={t('list')} className="flex flex-col gap-3">
            {items.map((item, index) => {
              const status = statusOf(item);
              const pending = pendingIds.has(item.activityId);
              const selected = wide && item.activityId === activeId;
              return (
                <li key={item.activityId}>
                  <button
                    type="button"
                    ref={(node) => {
                      if (node) triggers.current.set(item.activityId, node);
                      else triggers.current.delete(item.activityId);
                    }}
                    aria-haspopup={wide ? undefined : 'dialog'}
                    aria-current={selected ? 'true' : undefined}
                    onClick={() => setSelectedId(item.activityId)}
                    className={`flex min-h-16 w-full touch-manipulation items-center gap-3 rounded-2xl border-2 px-3 py-2.5 text-left transition-colors motion-reduce:transition-none ${FOCUS} ${selected ? 'border-site-navy bg-site-cyan-soft' : 'border-site-lift bg-white hover:bg-site-paper-2'}`}
                  >
                    <span className="num grid size-9 shrink-0 place-items-center rounded-xl bg-site-paper-2 font-display text-base font-bold text-site-ink">{index + 1}</span>
                    <span className="min-w-0 flex-1">
                      <span className="line-clamp-2 block font-display text-base leading-snug font-bold text-site-ink">{item.title}</span>
                      <span className="mt-1 flex flex-wrap items-center gap-1.5">
                        <StatusChip status={status} />
                        {pending ? (
                          <span className="inline-flex min-h-8 items-center gap-1.5 rounded-full border-2 border-site-orange bg-site-orange-soft px-3 font-display text-sm font-bold text-site-orange-ink">
                            <PendingIcon size={16} />
                            {t('pending')}
                          </span>
                        ) : null}
                      </span>
                    </span>
                    <ChevronRightIcon size={20} className="shrink-0 text-site-muted" />
                  </button>
                </li>
              );
            })}
          </ol>
          {wide && detail ? (
            <aside aria-labelledby={detailId} style={OWN_SCROLL} className={`sticky top-24 max-h-[calc(100dvh-8rem)] overflow-y-auto p-5 ${CARD}`}>
              {detail}
            </aside>
          ) : null}
        </div>
      </>
    );
  }

  return (
    <div className="flex min-h-dvh flex-col" style={headerStyle}>
      <header ref={headerRef} className="sticky top-0 z-20 border-b-2 border-site-lift bg-white pt-[env(safe-area-inset-top)]">
        <div className="mx-auto flex w-full max-w-[1180px] items-center gap-3 px-3 py-2.5 sm:px-7">
          <Link
            href={`/courses/${courseId}`}
            aria-label={tl('toMap')}
            className={`flex h-12 shrink-0 items-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-3 font-display font-bold text-site-navy shadow-[0_3px_0_var(--site-lift)] sm:px-4 ${FOCUS}`}
          >
            <MapIcon size={20} />
            <span aria-hidden="true" className="hidden sm:inline">
              {tl('toMap')}
            </span>
          </Link>
          <div className="min-w-0 flex-1">
            <p className="font-display text-[13px] font-semibold text-site-muted">{t('kicker')}</p>
            <h1 className="line-clamp-2 font-display text-lg leading-tight font-bold text-site-ink sm:text-xl">{title}</h1>
          </div>
          {review.data ? (
            <p className="flex shrink-0 items-center gap-0.5 text-site-orange">
              {[1, 2, 3].map((n) => (
                <StarShape key={n} filled={n <= stars} size={26} className={n <= stars ? 'text-site-orange' : 'text-site-lift'} />
              ))}
              <span className="sr-only">{stars > 0 ? t('stars', { count: stars }) : t('noStars')}</span>
            </p>
          ) : null}
        </div>
      </header>
      <main data-lookup-scope className="mx-auto w-full max-w-[1180px] flex-1 px-4 pt-5 pb-10 lg:pt-8">{body}</main>
      <SelectionLookup />
      {!wide && active && detail ? (
        <Sheet labelledBy={detailId} closeLabel={t('close')} onClose={closeSheet}>
          {detail}
        </Sheet>
      ) : null}
    </div>
  );
}

/**
 * Bottom sheet của điện thoại: `<dialog>` mở bằng `showModal()` nên trình duyệt lo focus trap (phần còn lại của trang bị khoá), Esc đóng và trả focus; vẫn trả
 * focus bằng tay ở `onClose` của người dùng. Bấm nền tối đóng. Cuộn nằm trong thân sheet, nút Đóng ghim góc phải (48px).
 */
function Sheet({ labelledBy, closeLabel, onClose, children }: { labelledBy: string; closeLabel: string; onClose: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const dialog = ref.current;
    if (dialog && !dialog.open) dialog.showModal();
    // Khoá cuộn nền khi sheet mở (iOS vẫn cuộn trang sau hộp thoại modal); trả lại đúng giá trị cũ khi đóng. Sheet bị gỡ khỏi DOM (xoay máy, vượt 768px) thì trình duyệt tự đưa hộp thoại ra khỏi top layer; KHÔNG gọi `close()` ở đây (StrictMode chạy cleanup rồi dựng lại, sự kiện `close` sẽ bỏ chọn bài).
    const root = document.documentElement;
    const before = root.style.overflow;
    root.style.overflow = 'hidden';
    return () => {
      root.style.overflow = before;
    };
  }, []);
  return (
    <dialog
      ref={ref}
      aria-labelledby={labelledBy}
      aria-modal="true"
      onClose={onClose}
      onClick={(event) => {
        if (event.target === event.currentTarget) ref.current?.close();
      }}
      className="fixed inset-x-0 top-auto bottom-0 m-0 max-h-none w-full max-w-none overflow-hidden rounded-t-3xl border-2 border-b-0 border-site-lift bg-white p-0 shadow-[0_-6px_0_var(--site-lift)] backdrop:bg-black/50 motion-safe:animate-[kid-rise_220ms_ease-out]"
    >
      <div className="relative" style={SHEET_SCROLL}>
        <div aria-hidden="true" className="mx-auto mt-2 h-1.5 w-12 rounded-full bg-site-lift" />
        <button
          type="button"
          onClick={() => ref.current?.close()}
          className={`absolute top-1 right-2 z-20 grid size-12 touch-manipulation place-items-center rounded-full bg-site-paper-2 text-site-ink ${FOCUS}`}
        >
          <CloseShape size={22} />
          <span className="sr-only">{closeLabel}</span>
        </button>
        <div data-lookup-scope className="max-h-[calc(88dvh-1rem)] overflow-y-auto overscroll-contain px-5 pt-12 pb-[max(env(safe-area-inset-bottom),1.5rem)]">{children}</div>
      </div>
    </dialog>
  );
}
