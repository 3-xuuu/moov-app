'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useCallback, useEffect, useId, useMemo, useRef, useState } from 'react';
import { FlagIcon, PlayIcon } from '../../hub/icons';
import { useStudentProgress } from '../../hub/queries';
import { CoursePanel } from '../CoursePanel';
import { characterSrc } from '../rooms/character';
import { isExam, lessonDone, type CourseState, type MapLesson } from '../model';
import { scoreOf, starsOf } from '../../review/model';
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
                  world={world.slug}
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
  world,
  label,
  onPress,
}: {
  ref: (el: HTMLButtonElement | null) => void;
  x: number;
  y: number;
  item: MapLesson;
  state: NodeState;
  selected: boolean;
  /** Slug thế giới: quyết định hình dáng, chất liệu và hoạ tiết của nút (xem `WORLD_NODES`). */
  world: string;
  label: string;
  onPress: () => void;
}) {
  const exam = isExam(item.lesson);
  const cfg = nodeConfigOf(world);
  const score = scoreOf(item.lesson);
  const stars = score === null ? 1 : Math.max(1, starsOf(score));
  const size = exam ? 'w-[clamp(72px,calc(var(--u)*21),116px)]' : 'w-[clamp(58px,calc(var(--u)*16),90px)]';
  return (
    <button
      ref={ref}
      type="button"
      onClick={onPress}
      aria-label={label}
      aria-current={state === 'current' ? 'step' : undefined}
      aria-pressed={selected}
      data-state={state}
      className={`trail-node absolute z-[3] aspect-square -translate-x-1/2 -translate-y-1/2 touch-manipulation transition-transform focus-visible:outline-4 focus-visible:outline-offset-4 focus-visible:outline-site-navy active:scale-95 ${size}`}
      style={{ left: `${x}%`, top: `${y}%`, minWidth: 48, minHeight: 48 }}
    >
      {state === 'current' ? <span aria-hidden="true" className="trail-ring pointer-events-none absolute inset-[6%] rounded-[30%] border-4 border-[#ffb347]" /> : null}
      <WorldModule cfg={cfg} state={state} exam={exam} selected={selected} />
      {/* Chữ số và biểu tượng nằm giữa lõi của nút (tâm lõi theo hình dáng của từng thế giới). */}
      <span className="pointer-events-none absolute inset-x-0 grid -translate-y-1/2 place-items-center" style={{ top: `${cfg.cy}%`, color: state === 'done' ? '#ffffff' : cfg.text }}>
        {state === 'locked' ? (
          <LockIcon className="size-[34%] text-[#9aa5b8]" />
        ) : state === 'current' ? (
          <PlayIcon size={28} className="text-[#2a1300]" />
        ) : exam ? (
          <FlagIcon size={26} />
        ) : (
          <span className="num font-display text-[clamp(18px,calc(var(--u)*5.4),30px)] font-extrabold">{item.number}</span>
        )}
      </span>
      {state === 'done' ? (
        // Số sao thật của bài (như màn xem lại): 3 ô, ô chưa đạt mờ đi. Api cũ không có điểm thì giữ một sao như trước.
        <span aria-hidden="true" className="pointer-events-none absolute inset-x-0 -bottom-[8%] flex items-end justify-center gap-[1%]">
          {[1, 2, 3].map((n) => (
            <DoneStar key={n} dim={n > stars} className={`size-[28%] ${n === 2 ? 'mb-[3%]' : ''}`} />
          ))}
        </span>
      ) : null}
    </button>
  );
}

/**
 * Huy hiệu "đã xong" ở góc nút: sao vàng năm cánh bo tròn, viền navy dày, ánh sáng phía trên và một chấm lấp lánh; nằm trên nền tối hay sáng đều rõ. Chỉ để trang trí
 * (nghĩa "đã xong" đã có trong tên truy cập của nút).
 */
function DoneStar({ className, dim = false }: { className?: string; dim?: boolean }) {
  const id = useId();
  const star = 'M50 8 L61.8 34.6 L90.8 37.6 L69.2 57 L75.6 85.4 L50 70.6 L24.4 85.4 L30.8 57 L9.2 37.6 L38.2 34.6 Z';
  return (
    <svg viewBox="0 0 100 100" aria-hidden="true" className={`overflow-visible ${dim ? 'opacity-40 grayscale' : ''} ${className ?? ''}`}>
      <defs>
        <linearGradient id={`${id}s`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#fff2a8" />
          <stop offset="0.55" stopColor="#ffd23f" />
          <stop offset="1" stopColor="#f2a313" />
        </linearGradient>
      </defs>
      <path d={star} transform="translate(0 5)" fill="#0b1f44" stroke="#0b1f44" strokeWidth="14" strokeLinejoin="round" />
      <path d={star} fill={`url(#${id}s)`} stroke="#0b1f44" strokeWidth="9" strokeLinejoin="round" paintOrder="stroke" />
      <path d="M38 38 L50 22" fill="none" stroke="#ffffff" strokeWidth="5" strokeLinecap="round" opacity="0.8" />
    </svg>
  );
}

/**
 * Mỗi thế giới một kiểu nút (hình khung, chất liệu, hoạ tiết) cùng một bộ trạng thái: đã xong (lõi màu chính của thế giới, có sao), đang học (lõi cam, vòng nhịp), chưa học (lõi sáng),
 * khoá (xám tối, ổ khoá). Trạng thái đi bằng chữ, biểu tượng và đèn báo, màu chỉ là phụ. Khoá và "đang học" dùng chung màu ở mọi thế giới để em nhận ra ngay "mình đang ở đâu".
 */
type NodeConfig = {
  /** Đường viền khung (hệ toạ độ 0..100, chừa 6 đơn vị phía dưới cho bóng đổ). */
  plate: string;
  /** Tâm lõi (cy, %) và bán kính; cũng là chỗ đặt chữ số. */
  cy: number;
  r: number;
  /** Chỗ đặt đèn báo ở mép trên. */
  ledY: number;
  plateColors: [string, string];
  rim: string;
  doneRim: string;
  openCore: [string, string];
  doneCore: [string, string];
  /** Màu chữ số trên lõi sáng. */
  text: string;
  /** Màu đèn báo: chưa học, đã xong. */
  led: [string, string];
  deco: 'bolts' | 'sparkles' | 'leaves' | 'bubbles' | 'gems' | 'stars' | 'snow' | 'rivets';
  decoColor: string;
};

const SHAPES = {
  octagon: 'M32 4H68L93 29V65L68 90H32L7 65V29Z',
  circle: 'M7 47a43 43 0 1 0 86 0a43 43 0 1 0 -86 0Z',
  hexagon: 'M50 3L90 25V69L50 91L10 69V25Z',
  shield: 'M12 8H88V52C88 72 70 85 50 92C30 85 12 72 12 52Z',
  block: 'M16 8H84Q93 8 93 17V77Q93 86 84 86H16Q7 86 7 77V17Q7 8 16 8Z',
  cloud: 'M24 84C11 84 5 74 7 65C9 55 17 52 22 52C20 36 33 27 45 31C52 17 76 19 80 38C92 38 96 52 92 64C90 78 80 84 70 84Z',
} as const;

const WORLD_NODES: Record<string, NodeConfig> = {
  robot: { plate: SHAPES.octagon, cy: 48, r: 25, ledY: 12, plateColors: ['#f6f9fe', '#c3d1e5'], rim: '#8ea6c8', doneRim: '#2559b8', openCore: ['#ffffff', '#d7e4f7'], doneCore: ['#4fd8ff', '#2559b8'], text: '#18408a', led: ['#38e1ff', '#3dff9a'], deco: 'bolts', decoColor: '#8793a8' },
  sky: { plate: SHAPES.cloud, cy: 58, r: 21, ledY: 27, plateColors: ['#ffffff', '#d3eafa'], rim: '#7fbbe8', doneRim: '#2f86d6', openCore: ['#ffffff', '#e1f1fc'], doneCore: ['#5fbaf5', '#2a78cf'], text: '#1f5f9e', led: ['#7fd3ff', '#3dff9a'], deco: 'sparkles', decoColor: '#9fd0f2' },
  jungle: { plate: SHAPES.circle, cy: 47, r: 25, ledY: 10, plateColors: ['#b98a56', '#7a5430'], rim: '#4d3320', doneRim: '#2c6f35', openCore: ['#f6e8bf', '#d8bf86'], doneCore: ['#7be06a', '#2c8a3c'], text: '#5a3b1e', led: ['#ffe08a', '#7dff7a'], deco: 'leaves', decoColor: '#3f9a3f' },
  ocean: { plate: SHAPES.circle, cy: 47, r: 25, ledY: 10, plateColors: ['#e8fbfb', '#a9e0e6'], rim: '#3fa9b8', doneRim: '#0e7490', openCore: ['#ffffff', '#d2f1f4'], doneCore: ['#3fd6d0', '#0b7fa8'], text: '#0b5e78', led: ['#9ff3ff', '#3dff9a'], deco: 'bubbles', decoColor: '#ffffff' },
  pyramid: { plate: SHAPES.block, cy: 47, r: 25, ledY: 14, plateColors: ['#f6d98f', '#d6a850'], rim: '#a8741e', doneRim: '#0f766e', openCore: ['#fff3cf', '#f0d08a'], doneCore: ['#4fe0c8', '#0f8f86'], text: '#7a4a0c', led: ['#ffe08a', '#7dffe0'], deco: 'gems', decoColor: '#c2410c' },
  space: { plate: SHAPES.circle, cy: 47, r: 25, ledY: 10, plateColors: ['#3a3f7a', '#1a1c45'], rim: '#7c6cf0', doneRim: '#a855f7', openCore: ['#5a5fae', '#33377a'], doneCore: ['#c084fc', '#6d28d9'], text: '#eceaff', led: ['#9ad7ff', '#ffe08a'], deco: 'stars', decoColor: '#ffffff' },
  ice: { plate: SHAPES.hexagon, cy: 47, r: 25, ledY: 11, plateColors: ['#f2fcff', '#bfe6f5'], rim: '#6cc0e6', doneRim: '#1f78c8', openCore: ['#ffffff', '#dff4fb'], doneCore: ['#5fd0f5', '#1f78c8'], text: '#1d6a96', led: ['#b8ecff', '#3dff9a'], deco: 'snow', decoColor: '#7ac7ea' },
  castle: { plate: SHAPES.shield, cy: 46, r: 25, ledY: 15, plateColors: ['#d9dde5', '#9aa3b4'], rim: '#5c6577', doneRim: '#9b1c24', openCore: ['#f4f6fa', '#d3d8e2'], doneCore: ['#ff7a7a', '#c0262d'], text: '#3b4254', led: ['#ffe08a', '#ffd23f'], deco: 'rivets', decoColor: '#e0b43a' },
};

/** Khoá và đang học dùng chung ở mọi thế giới. */
const LOCKED = { plate: ['#69758a', '#3d4759'] as [string, string], rim: '#8793a8', core: ['#2e3646', '#1f2532'] as [string, string], led: '#ff5a4d' };
const CURRENT = { rim: '#ffb347', core: ['#ffb347', '#f0701a'] as [string, string] };

/** Thế giới tuỳ chỉnh hay chưa có kiểu riêng: dùng kiểu module máy. */
const nodeConfigOf = (world: string): NodeConfig => WORLD_NODES[world] ?? WORLD_NODES.robot!;

function Deco({ kind, color, locked }: { kind: NodeConfig['deco']; color: string; locked: boolean }) {
  const o = locked ? 0.35 : 1;
  switch (kind) {
    case 'bolts':
    case 'rivets':
      return (
        <g opacity={o}>
          {[[22, 20], [78, 20], [22, 74], [78, 74]].map(([x, y]) => (
            <circle key={`${x}${y}`} cx={x} cy={y} r="2.6" fill={color} stroke="#3d4759" strokeWidth="1" />
          ))}
        </g>
      );
    case 'sparkles':
      return (
        <g opacity={o} fill={color}>
          {[[24, 66], [76, 66], [50, 80]].map(([x, y]) => (
            <path key={`${x}${y}`} d={`M${x} ${y - 5}L${x + 1.6} ${y - 1.6}L${x + 5} ${y}L${x + 1.6} ${y + 1.6}L${x} ${y + 5}L${x - 1.6} ${y + 1.6}L${x - 5} ${y}L${x - 1.6} ${y - 1.6}Z`} />
          ))}
        </g>
      );
    case 'leaves':
      return (
        <g opacity={o} fill={color} stroke="#1f5a2a" strokeWidth="1">
          {[[17, 30, -40], [83, 30, 40], [17, 66, 40], [83, 66, -40]].map(([x, y, a]) => (
            <ellipse key={`${x}${y}`} cx={x} cy={y} rx="3.4" ry="7" transform={`rotate(${a} ${x} ${y})`} />
          ))}
        </g>
      );
    case 'bubbles':
      return (
        <g opacity={o} fill="none" stroke={color} strokeWidth="1.8">
          {[[20, 30, 4], [80, 64, 3.4], [76, 28, 2.4], [22, 68, 2.8]].map(([x, y, r]) => (
            <circle key={`${x}${y}`} cx={x} cy={y} r={r} />
          ))}
        </g>
      );
    case 'gems':
      return (
        <g opacity={o} fill={color} stroke="#7a2e0a" strokeWidth="1">
          {[[20, 20], [80, 20], [20, 74], [80, 74]].map(([x, y]) => (
            <path key={`${x}${y}`} d={`M${x} ${y - 4}L${x + 4} ${y}L${x} ${y + 4}L${x - 4} ${y}Z`} />
          ))}
        </g>
      );
    case 'stars':
      return (
        <g opacity={o} fill={color}>
          {[[20, 24, 2.2], [82, 30, 1.6], [18, 66, 1.6], [80, 70, 2.4], [50, 84, 1.4]].map(([x, y, r]) => (
            <circle key={`${x}${y}`} cx={x} cy={y} r={r} />
          ))}
        </g>
      );
    case 'snow':
      return (
        <g opacity={o} stroke={color} strokeWidth="2" strokeLinecap="round">
          {[[22, 30], [78, 30], [22, 66], [78, 66]].map(([x, y]) => (
            <path key={`${x}${y}`} d={`M${x - 4} ${y}H${x + 4}M${x} ${y - 4}V${y + 4}M${x - 2.8} ${y - 2.8}L${x + 2.8} ${y + 2.8}M${x + 2.8} ${y - 2.8}L${x - 2.8} ${y + 2.8}`} />
          ))}
        </g>
      );
  }
}

/**
 * Nút bài của bản đồ đường mòn: khung theo hình dáng của thế giới (bát giác máy, mây, đá tròn, bong bóng, khối cát, hành tinh, tinh thể, khiên), đổ bóng dày như nút cũ, hoạ tiết,
 * đèn báo trạng thái ở mép trên và lõi tròn phát sáng. Bài kiểm tra có thêm viền sọc vàng đen. Chữ số và biểu tượng do nút vẽ đè lên.
 */
function WorldModule({ cfg, state, exam, selected }: { cfg: NodeConfig; state: NodeState; exam: boolean; selected: boolean }) {
  const id = useId();
  const locked = state === 'locked';
  const plateColors = locked ? LOCKED.plate : cfg.plateColors;
  const rim = locked ? LOCKED.rim : state === 'current' ? CURRENT.rim : state === 'done' ? cfg.doneRim : cfg.rim;
  const core = locked ? LOCKED.core : state === 'current' ? CURRENT.core : state === 'done' ? cfg.doneCore : cfg.openCore;
  const led = locked ? LOCKED.led : state === 'current' ? '#ffd23f' : state === 'done' ? cfg.led[1] : cfg.led[0];
  const decoColor = locked ? '#8793a8' : cfg.decoColor;
  return (
    <svg viewBox="0 0 100 100" aria-hidden="true" className="absolute inset-0 size-full overflow-visible">
      <defs>
        <linearGradient id={`${id}p`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor={plateColors[0]} />
          <stop offset="1" stopColor={plateColors[1]} />
        </linearGradient>
        <radialGradient id={`${id}c`} cx="0.4" cy="0.3" r="0.9">
          <stop offset="0" stopColor={core[0]} />
          <stop offset="1" stopColor={core[1]} />
        </radialGradient>
        <filter id={`${id}g`} x="-50%" y="-50%" width="200%" height="200%">
          <feGaussianBlur stdDeviation="3" />
        </filter>
      </defs>
      <path d={cfg.plate} transform="translate(0 6)" fill="#0b1f44" stroke="#0b1f44" strokeWidth="6" strokeLinejoin="round" />
      {selected ? <path d={cfg.plate} fill="none" stroke="#ffffff" strokeWidth="13" strokeLinejoin="round" /> : null}
      <path d={cfg.plate} fill={`url(#${id}p)`} stroke={selected ? '#0b1f44' : rim} strokeWidth="4" strokeLinejoin="round" />
      {exam ? (
        <>
          <path d={cfg.plate} fill="none" stroke="#1b2333" strokeWidth="3.2" strokeLinejoin="round" transform="translate(50 47) scale(0.9) translate(-50 -47)" />
          <path d={cfg.plate} fill="none" stroke="#ffd23f" strokeWidth="3.2" strokeDasharray="7 7" strokeLinejoin="round" transform="translate(50 47) scale(0.9) translate(-50 -47)" />
        </>
      ) : null}
      <Deco kind={cfg.deco} color={decoColor} locked={locked} />
      <circle cx="50" cy={cfg.cy} r={cfg.r + 4} fill="#25314a" opacity="0.18" />
      {state === 'current' || state === 'done' ? <circle cx="50" cy={cfg.cy} r={cfg.r + 1} fill={core[0]} opacity="0.55" filter={`url(#${id}g)`} /> : null}
      <circle cx="50" cy={cfg.cy} r={cfg.r} fill={`url(#${id}c)`} stroke={rim} strokeWidth="2.5" />
      <path d={`M${50 - cfg.r * 0.64} ${cfg.cy - cfg.r * 0.4}A${cfg.r * 0.76} ${cfg.r * 0.76} 0 0 1 50 ${cfg.cy - cfg.r * 0.76}`} fill="none" stroke="#ffffff" strokeWidth="3" strokeLinecap="round" opacity={locked ? 0.15 : 0.55} />
      <circle cx="50" cy={cfg.ledY} r="3.4" fill={led} stroke="#1b2333" strokeWidth="1.2" />
      {!locked ? <circle cx="50" cy={cfg.ledY} r="6" fill={led} opacity="0.35" filter={`url(#${id}g)`} /> : null}
    </svg>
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
