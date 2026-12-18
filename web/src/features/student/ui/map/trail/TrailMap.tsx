'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { FlagIcon, PlayIcon, StarIcon } from '../../hub/icons';
import { useStudentProgress } from '../../hub/queries';
import { CoursePanel } from '../CoursePanel';
import { characterSrc } from '../rooms/character';
import { isExam, lessonDone, type CourseState, type MapLesson } from '../model';
import { worldOfCourse } from '@/shared/worlds';
import type { TrailSpec } from '../rooms/customWorld';
import { layoutTrail, midpoint, nodeState, type NodeState } from './layout';

/**
 * Bản đồ đường mòn (Nhóm 13, kiểu Flyer): MỘT ảnh tile nhìn từ trên xuống, con đường vẽ sẵn, mép trên khớp mép dưới, lặp theo chiều dọc; nút bài đặt theo chấm của trung tâm (THEO THỨ
 * TỰ, hết chấm thì ảnh lặp lại). Đi từ trên xuống. Banner chặng dính ở trên cho biết đang ở chặng nào. Khoá mềm: bài sau bài đang học chưa làm thì khoá, bấm chỉ báo "xong bài X là mở".
 * Nút cỡ theo bề rộng bản đồ (container query), nên tablet và máy tính không bị nút nhỏ xíu. Ảnh chỉ tải khi gần màn hình (trừ ảnh có bài đang học). Giảm chuyển động tắt nhịp và cuộn mượt.
 * Bản đồ trải hết bề ngang màn hình (tối đa theo ảnh gốc 2048 px), không còn dải nền hai bên.
 */
export function TrailMap({
  course,
  trail,
  lessons,
  currentId,
  selectedId,
  onSelect,
  onReplayIntro,
}: {
  course: CourseState;
  trail: TrailSpec;
  lessons: MapLesson[];
  currentId: string | null;
  selectedId: string | null;
  onSelect: (id: string) => void;
  /** Bấm "Xem lại truyện" trong bảng Khoá học: đóng bảng rồi mở truyện mở đầu. */
  onReplayIntro?: () => void;
}) {
  const t = useTranslations('student.map');
  const horizontal = trail.dir === 'h';
  const { tiles, nodes } = useMemo(() => layoutTrail(lessons.length, trail.pins, horizontal), [lessons.length, trail.pins, horizontal]);
  const scroller = useRef<HTMLDivElement>(null);
  const current = lessons.find((item) => item.lesson.id === currentId) ?? null;
  const currentIndexForCharacter = current ? lessons.indexOf(current) : -1;
  const currentNode = currentIndexForCharacter >= 0 ? nodes[currentIndexForCharacter] : undefined;
  const world = worldOfCourse(course.courseId ?? '', course.world);
  const character = characterSrc(useStudentProgress().data?.outfit, world.slug);
  const picked = lessons.find((item) => item.lesson.id === selectedId);
  const reviewBar = !!picked && !isExam(picked.lesson) && lessonDone(picked.lesson);
  const currentIndex = current ? lessons.indexOf(current) : -1;
  const currentTile = currentIndex >= 0 ? nodes[currentIndex]?.tile ?? 0 : 0;
  const nodeRefs = useRef(new Map<string, HTMLButtonElement>());
  const [bannerModule, setBannerModule] = useState(current?.moduleIndex ?? lessons[0]?.moduleIndex ?? 0);
  const [hint, setHint] = useState<string | null>(null);
  const [currentVisible, setCurrentVisible] = useState(true);
  const panelRef = useRef<HTMLDialogElement>(null);

  // Mở bản đồ: cuộn tới bài đang học (giữa màn). `auto` thay vì `smooth` khi người dùng chọn giảm chuyển động.
  const scrolled = useRef(false);
  useEffect(() => {
    if (scrolled.current || !currentId) return;
    const node = nodeRefs.current.get(currentId);
    if (!node) return;
    scrolled.current = true;
    const calm = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    reveal(node, horizontal, calm);
  }, [currentId, trail, horizontal]);

  // Banner chặng theo vị trí cuộn: chặng của nút cuối cùng đã lên tới 45% chiều cao màn.
  useEffect(() => {
    let frame = 0;
    const update = () => {
      frame = 0;
      // Chặng của nút đang nằm ngay dưới banner dính (tối đa ~200 px từ đỉnh màn), không phải giữa màn: nút giữa màn là chặng KẾ nếu banner đã đổi.
      // Đi ngang: mốc là 30% bề rộng khung cuộn tính từ mép trái.
      const box = scroller.current?.getBoundingClientRect();
      const probe = horizontal && box ? box.left + box.width * 0.3 : 200;
      let found = lessons[0]?.moduleIndex ?? 0;
      for (const [i, item] of lessons.entries()) {
        const el = nodeRefs.current.get(item.lesson.id ?? String(i));
        if (!el) continue;
        const r = el.getBoundingClientRect();
        if ((horizontal ? r.left + r.width / 2 : r.top) <= probe) found = item.moduleIndex;
      }
      setBannerModule(found);
    };
    const onScroll = () => {
      if (!frame) frame = window.requestAnimationFrame(update);
    };
    update();
    window.addEventListener('scroll', onScroll, { passive: true });
    window.addEventListener('resize', onScroll);
    const box = scroller.current;
    box?.addEventListener('scroll', onScroll, { passive: true });
    return () => {
      box?.removeEventListener('scroll', onScroll);
      window.removeEventListener('scroll', onScroll);
      window.removeEventListener('resize', onScroll);
      if (frame) window.cancelAnimationFrame(frame);
    };
  }, [lessons, horizontal]);

  // Chuột có bánh xe dọc: cuộn bản đồ ngang theo bánh xe (không cần giữ Shift). Chạm và bàn phím cuộn ngang tự nhiên.
  useEffect(() => {
    const box = scroller.current;
    if (!horizontal || !box) return;
    const onWheel = (event: WheelEvent) => {
      if (event.ctrlKey || Math.abs(event.deltaY) <= Math.abs(event.deltaX)) return;
      // Hết đường cuộn ở hai đầu thì nhường cho trang cuộn dọc, không giữ chân người dùng.
      const atStart = box.scrollLeft <= 0 && event.deltaY < 0;
      const atEnd = box.scrollLeft + box.clientWidth >= box.scrollWidth - 1 && event.deltaY > 0;
      if (atStart || atEnd) return;
      event.preventDefault();
      box.scrollLeft += event.deltaY;
    };
    box.addEventListener('wheel', onWheel, { passive: false });
    return () => box.removeEventListener('wheel', onWheel);
  }, [horizontal]);

  // Nút "Về bài đang học" hiện khi nút hiện tại ra khỏi màn.
  useEffect(() => {
    const el = currentId ? nodeRefs.current.get(currentId) : undefined;
    if (!el) return;
    const observer = new IntersectionObserver(([entry]) => setCurrentVisible(entry?.isIntersecting ?? true), { threshold: 0.6 });
    observer.observe(el);
    return () => observer.disconnect();
  }, [currentId, nodes.length]);

  // Lời nhắc khoá tự tắt.
  useEffect(() => {
    if (!hint) return;
    const timer = window.setTimeout(() => setHint(null), 3500);
    return () => window.clearTimeout(timer);
  }, [hint]);

  const backToCurrent = useCallback(() => {
    if (!currentId) return;
    const calm = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    const el = nodeRefs.current.get(currentId);
    if (el) reveal(el, horizontal, calm);
  }, [currentId, horizontal]);

  const bannerTitle = lessons.find((item) => item.moduleIndex === bannerModule)?.module.title ?? '';
  const [w, h] = trail.ratio;
  // Thứ tự khung hình: ảnh gần bài đang học tải ngay, ảnh xa tải khi gần màn hình (lazy của trình duyệt).
  const tileList = Array.from({ length: tiles }, (_, i) => i);

  return (
    <div
      className={horizontal ? 'relative pb-28' : 'relative pb-40'}
      style={{
        backgroundColor: trail.sky,
        ...(trail.src
          ? {
              backgroundImage: `url(${JSON.stringify(trail.src)})`,
              backgroundSize: horizontal ? 'auto 100%' : '100% auto',
              backgroundRepeat: horizontal ? 'repeat-x' : 'repeat-y',
              backgroundPosition: 'center top',
            }
          : {}),
      }}
    >
      <div className="pointer-events-none sticky top-[4.75rem] z-10 flex h-0 items-start justify-center px-3 lg:top-32">
        <p className="pointer-events-auto max-w-full truncate rounded-2xl bg-[var(--map-main)] px-4 py-2 text-center font-display text-base font-bold text-white shadow-[0_4px_0_var(--map-edge)] sm:text-lg" aria-live="polite">
          <span className="block text-[11px] font-semibold text-white/85">{t('trailChapter', { n: bannerModule + 1 })}</span>
          {bannerTitle}
        </p>
      </div>

      <div
        ref={scroller}
        // Đi ngang: khung cao vừa màn hình, cuộn ngang; focus được để bàn phím (mũi tên) cuộn.
        tabIndex={horizontal ? 0 : undefined}
        role={horizontal ? 'region' : undefined}
        aria-label={horizontal ? t('trailPath') : undefined}
        className={horizontal ? 'mt-2 h-[calc(100dvh-11rem)] min-h-[420px] overflow-x-auto overflow-y-hidden overscroll-x-contain focus-visible:outline-4 focus-visible:-outline-offset-4 focus-visible:outline-site-navy' : undefined}
      >
      <div
        className={
          horizontal
            ? 'relative h-full [container-type:size]'
            : 'relative w-full [container-type:inline-size]'
        }
        style={{ aspectRatio: horizontal ? `${w * tiles} / ${h}` : `${w} / ${h * tiles}`, '--u': horizontal ? '1cqh' : '1cqi' } as React.CSSProperties}
      >
        <ol aria-label={horizontal ? undefined : t('trailPath')} className="contents">
          {tileList.map((tile) => (
            <li key={tile} aria-hidden="true" className={horizontal ? 'absolute inset-y-0' : 'absolute inset-x-0'} style={horizontal ? { left: `${(tile / tiles) * 100}%`, width: `${100 / tiles}%` } : { top: `${(tile / tiles) * 100}%`, height: `${100 / tiles}%` }}>
              {trail.src ? (
                <img
                  src={trail.src}
                  srcSet={trail.srcSm ? `${trail.srcSm} 512w, ${trail.src} 2048w` : undefined}
                  sizes="100vw"
                  alt=""
                  width={w}
                  height={h}
                  loading={Math.abs(tile - currentTile) <= 1 ? 'eager' : 'lazy'}
                  decoding="async"
                  draggable={false}
                  className="block size-full select-none"
                />
              ) : null}
            </li>
          ))}
          {lessons.map((item, i) => {
            const node = nodes[i];
            if (!node) return null;
            const prev = i > 0 ? lessons[i - 1] : null;
            const stageStart = prev !== null && prev.moduleIndex !== item.moduleIndex ? midpoint(nodes[i - 1]!, node) : null;
            const state = nodeState({
              done: lessonDone(item.lesson),
              isCurrent: item.lesson.id === currentId,
              number: item.number,
              currentNumber: current?.number ?? null,
              activitiesDone: item.lesson.activitiesDone ?? 0,
            });
            const label = nodeLabel(t, item, state, current?.number ?? 1);
            const id = item.lesson.id ?? String(i);
            return (
              <li key={id} className="contents">
                {stageStart ? (
                  <span
                    className="pointer-events-none absolute z-[2] -translate-x-1/2 -translate-y-1/2 rounded-full bg-white/95 px-3 py-1 text-xs font-bold whitespace-nowrap text-site-ink shadow-md"
                    style={{ left: `${stageStart.x}%`, top: `${stageStart.y}%` }}
                  >
                    {t('trailChapter', { n: item.moduleIndex + 1 })}
                  </span>
                ) : null}
                <NodeButton
                  ref={(el) => {
                    if (el) nodeRefs.current.set(id, el);
                    else nodeRefs.current.delete(id);
                  }}
                  x={node.x}
                  y={node.y}
                  item={item}
                  state={state}
                  selected={item.lesson.id === selectedId}
                  label={label}
                  onPress={() => {
                    if (state === 'locked') setHint(t('trailLockedHint', { n: current?.number ?? 1 }));
                    else onSelect(id);
                  }}
                />
              </li>
            );
          })}
        </ol>
        {current && currentNode ? (
          <img
            src={character}
            alt=""
            aria-hidden="true"
            draggable={false}
            className="rooms-hop pointer-events-none absolute z-[2] w-[clamp(56px,calc(var(--u)*17),108px)] max-w-none object-contain drop-shadow-[0_8px_12px_rgba(15,23,42,0.28)] select-none"
            style={{
              left: `${currentNode.x}%`,
              top: `${currentNode.y}%`,
              transform: `translate(${currentNode.x > 52 ? 'calc(-100% - var(--u)*9)' : 'var(--u)*9'}, -50%)`,
            }}
          />
        ) : null}
      </div>
      </div>

      {/* Bài đã xong có thêm hàng nút "Xem lại bài" ở thanh dưới (CourseMap.MobileLessonBar): nâng nút nổi lên cho khỏi đè. */}
      <div className={`pointer-events-none fixed inset-x-0 z-20 flex flex-col items-center gap-2 px-3 ${reviewBar ? 'bottom-[11.5rem]' : 'bottom-[7.5rem]'}`}>
        <button
          type="button"
          onClick={() => panelRef.current?.showModal()}
          className="pointer-events-auto inline-flex min-h-12 touch-manipulation items-center gap-2 self-end rounded-full bg-white px-5 font-display text-sm font-bold text-site-ink shadow-lg focus-visible:outline-4 focus-visible:outline-offset-2 focus-visible:outline-site-navy"
        >
          {t('trailBackpack')}
        </button>
        {hint ? (
          <p role="status" className="pointer-events-auto rounded-2xl bg-site-navy px-4 py-2 text-center font-display text-sm font-bold text-white shadow-lg">
            {hint}
          </p>
        ) : null}
        {currentId && !currentVisible ? (
          <button
            type="button"
            onClick={backToCurrent}
            className="pointer-events-auto inline-flex min-h-12 touch-manipulation items-center gap-2 rounded-full bg-site-navy px-5 font-display text-sm font-bold text-white shadow-lg focus-visible:outline-4 focus-visible:outline-offset-2 focus-visible:outline-site-orange"
          >
            <PlayIcon size={14} />
            {t('trailBackCurrent')}
          </button>
        ) : null}
      </div>
      <dialog
        ref={panelRef}
        aria-label={t('trailBackpack')}
        onClick={(event) => {
          if (event.target === event.currentTarget) panelRef.current?.close();
        }}
        className="m-auto max-h-[90dvh] w-[min(94vw,470px)] overflow-y-auto rounded-[28px] bg-transparent p-0 backdrop:bg-black/50"
      >
        <div className="relative">
          <CoursePanel
            course={course}
            lessons={lessons}
            currentModule={bannerModule}
            onReplayIntro={
              onReplayIntro
                ? () => {
                    panelRef.current?.close();
                    onReplayIntro();
                  }
                : undefined
            }
            onPickModule={(index) => {
              panelRef.current?.close();
              const first = lessons.find((item) => item.moduleIndex === index);
              const el = first ? nodeRefs.current.get(first.lesson.id ?? String(lessons.indexOf(first))) : undefined;
              if (el) reveal(el, horizontal, window.matchMedia('(prefers-reduced-motion: reduce)').matches);
            }}
          />
          <button
            type="button"
            onClick={() => panelRef.current?.close()}
            className="absolute top-2 right-2 min-h-12 touch-manipulation rounded-full bg-white px-4 font-display text-sm font-bold text-site-ink shadow focus-visible:outline-4 focus-visible:outline-site-navy"
          >
            {t('trailClose')}
          </button>
        </div>
      </dialog>
    </div>
  );
}

function nodeLabel(t: ReturnType<typeof useTranslations>, item: MapLesson, state: NodeState, currentNumber: number): string {
  const lesson = item.lesson;
  const status =
    state === 'done' ? t('nodeDone') : state === 'current' ? t('nodeCurrent') : state === 'locked' ? t('trailLockedHint', { n: currentNumber }) : t('nodeProgress', { done: lesson.activitiesDone ?? 0, total: lesson.activitiesTotal ?? 0 });
  return `${t('lessonNumber', { n: item.number })}: ${lesson.title ?? ''}. ${isExam(lesson) ? t('exam') + '. ' : ''}${status}`;
}

function NodeButton({
  ref,
  x,
  y,
  item,
  state,
  selected,
  label,
  onPress,
}: {
  ref: (el: HTMLButtonElement | null) => void;
  x: number;
  y: number;
  item: MapLesson;
  state: NodeState;
  selected: boolean;
  label: string;
  onPress: () => void;
}) {
  const exam = isExam(item.lesson);
  const face =
    state === 'locked'
      ? 'bg-white/90 text-site-text-2'
      : state === 'current'
        ? 'bg-site-orange text-site-night'
        : state === 'done'
          ? 'bg-[var(--map-main)] text-white'
          : 'bg-white text-site-ink';
  const size = exam ? 'w-[clamp(64px,calc(var(--u)*19),104px)]' : 'w-[clamp(52px,calc(var(--u)*14),80px)]';
  return (
    <button
      ref={ref}
      type="button"
      onClick={onPress}
      aria-label={label}
      aria-current={state === 'current' ? 'step' : undefined}
      aria-pressed={selected}
      data-state={state}
      className={`trail-node absolute z-[3] grid aspect-square -translate-x-1/2 -translate-y-1/2 touch-manipulation place-items-center font-display text-[clamp(18px,calc(var(--u)*5),28px)] font-extrabold shadow-[0_5px_0_var(--map-edge)] transition-transform focus-visible:outline-4 focus-visible:outline-offset-4 focus-visible:outline-site-navy active:scale-95 ${size} ${exam ? 'rounded-[28%]' : 'rounded-full'} ${face} ${selected ? 'ring-4 ring-site-navy' : ''}`}
      style={{ left: `${x}%`, top: `${y}%`, minWidth: 48, minHeight: 48 }}
    >
      {state === 'locked' ? (
        <LockIcon className="size-[44%]" />
      ) : state === 'current' ? (
        <>
          <span aria-hidden="true" className="trail-ring pointer-events-none absolute inset-0 rounded-full border-4 border-site-orange" />
          <PlayIcon size={28} />
        </>
      ) : exam ? (
        <FlagIcon size={26} />
      ) : (
        <span className="num">{item.number}</span>
      )}
      {state === 'done' ? <StarIcon size={18} className="absolute -right-1 -bottom-1 fill-[var(--site-yellow,#ffd23f)] text-site-navy" /> : null}
    </button>
  );
}

function LockIcon({ className }: { className?: string }) {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" className={className}>
      <rect x="4" y="11" width="16" height="10" rx="2" />
      <path d="M8 11V7a4 4 0 0 1 8 0v4" />
    </svg>
  );
}

/** Đưa nút vào giữa khung nhìn: đi dọc cuộn trang theo chiều dọc, đi ngang cuộn khung theo chiều ngang (không đụng cuộn dọc của trang). */
function reveal(el: HTMLElement, horizontal: boolean, calm: boolean) {
  el.scrollIntoView(horizontal ? { block: 'nearest', inline: 'center', behavior: calm ? 'auto' : 'smooth' } : { block: 'center', behavior: calm ? 'auto' : 'smooth' });
}
