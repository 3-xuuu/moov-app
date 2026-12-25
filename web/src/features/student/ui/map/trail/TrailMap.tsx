'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { PlayIcon } from '../../hub/icons';
import { useStudentProgress } from '../../hub/queries';
import { CoursePanel } from '../CoursePanel';
import { characterSrc } from '../rooms/character';
import { isExam, lessonDone, type CourseState, type MapLesson } from '../model';
import { scoreOf, starsOf } from '../../review/model';
import { worldOfCourse, type WorldSlug } from '@/shared/worlds';
import type { TrailSpec } from '../rooms/customWorld';
import { BOTTOM_BAR, crowded, fitsZoom, layoutTrail, nameSpot, NODE_INSET, nodeState, TOP_BAR, type NodeState } from './layout';
import { useStudentBrand } from '../../brandContext';
import { RoundNode, SignNode } from './SignNode';
import { TrailTopBar } from './TrailTopBar';

/**
 * Bản đồ đường mòn (Nhóm 13, làm lại ở Nhóm 14): MỘT ảnh tile nhìn từ trên xuống, con đường vẽ sẵn, mép trên khớp mép dưới, lặp theo chiều dọc; nút bài đặt theo chấm (THEO THỨ TỰ, hết chấm thì ảnh lặp
 * lại). Nút là nhân vật mang số ôm bảng TÊN BÀI (`SignNode`); chấm sát nhau quá (`crowded`) hoặc trung tâm chọn "chỉ có số" (U6) thì cả bản đồ dùng nút tròn. Khoá mềm: bài sau bài đang học chưa làm thì khoá, bấm chỉ báo "xong bài X là mở".
 * Bản đồ trải hết màn hình, chỉ còn một thanh trên (`TrailTopBar`) và một cụm dưới (`bar`: nút "Học tiếp" hay thẻ của bài em vừa bấm). Nút cỡ theo bề rộng bản đồ (container query). Ảnh chỉ tải khi gần màn
 * hình (trừ ảnh có bài đang học). Giảm chuyển động tắt nhịp và cuộn mượt.
 */
export function TrailMap({
  course,
  trail,
  lessons,
  currentId,
  selectedId,
  onSelect,
  onReplayIntro,
  bar,
}: {
  course: CourseState;
  trail: TrailSpec;
  lessons: MapLesson[];
  currentId: string | null;
  selectedId: string | null;
  onSelect: (id: string) => void;
  /** Bấm "Xem lại truyện" trong bảng Khoá học: đóng bảng rồi mở truyện mở đầu. */
  onReplayIntro?: () => void;
  /** Cụm dưới đáy: nút vào bài đang học, hay thẻ của bài em chọn. */
  bar?: ReactNode;
}) {
  const t = useTranslations('student.map');
  const horizontal = trail.dir === 'h';
  const { tiles, nodes } = useMemo(() => layoutTrail(lessons.length, trail.pins, horizontal), [lessons.length, trail.pins, horizontal]);
  const zoom = !horizontal && fitsZoom(trail.pins);
  const scroller = useRef<HTMLDivElement>(null);
  const mapRef = useRef<HTMLDivElement>(null);
  // Chấm sát nhau hay không tuỳ cỡ thật của bản đồ, nên đo rồi mới chọn kiểu nút (đo trước khi vẽ ra màn, không nháy).
  const [across, setAcross] = useState(0);
  const [visible, setVisible] = useState(0);
  useLayoutEffect(() => {
    const el = mapRef.current;
    if (!el) return;
    const measure = () => {
      setAcross(horizontal ? el.clientHeight : el.clientWidth);
      setVisible(el.parentElement?.clientWidth ?? el.clientWidth);
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(el);
    return () => observer.disconnect();
  }, [horizontal]);
  const numbers = useStudentBrand().layout.map === 'NUMBERS';
  const compact = numbers || (across > 0 && crowded(trail.pins, trail.ratio, horizontal, across));
  const current = lessons.find((item) => item.lesson.id === currentId) ?? null;
  const currentIndex = current ? lessons.indexOf(current) : -1;
  const currentNode = currentIndex >= 0 ? nodes[currentIndex] : undefined;
  const world = worldOfCourse(course.courseId ?? '', course.world);
  const character = characterSrc(useStudentProgress().data?.outfit, world.slug);
  const currentTile = currentNode?.tile ?? 0;
  // Nhân vật đứng cạnh bài đang học: bài ở mép thì đứng phía trong; bài ở giữa thì đứng bên của bài trước (đường đi tiếp về bên kia), khỏi che nút nào.
  const before = currentIndex > 0 ? nodes[currentIndex - 1] : undefined;
  const currentName = compact && currentNode ? nameSpot(currentNode.x, across, visible) : undefined;
  const characterLeft = currentNode ? compact ? currentName?.side === 'right' : Math.abs(currentNode.x - 50) > 10 ? currentNode.x > 50 : before !== undefined && before.x < currentNode.x : false;
  // Nút tròn ở gần mép: tên bài phải nằm phía trong, bên ngoài hết chỗ, nên không vẽ nhân vật.
  const showCharacter = currentNode !== undefined && (horizontal || !currentName || currentName.outer);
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

  // Chặng ghi ở thanh trên theo vị trí cuộn: chặng của nút cuối cùng đã qua 55% khung nhìn, nên lúc mở bản đồ (bài đang học ở giữa màn) là chặng của chính bài đó.
  useEffect(() => {
    let frame = 0;
    const update = () => {
      frame = 0;
      const box = scroller.current?.getBoundingClientRect();
      const probe = horizontal && box ? box.left + box.width * 0.55 : window.innerHeight * 0.55;
      let found = lessons[0]?.moduleIndex ?? 0;
      for (const [i, item] of lessons.entries()) {
        const el = nodeRefs.current.get(item.lesson.id ?? String(i));
        if (!el) continue;
        const r = el.getBoundingClientRect();
        if ((horizontal ? r.left + r.width / 2 : r.top + r.height / 2) <= probe) found = item.moduleIndex;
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

  // Bài đang học còn trên màn thì thanh trên ghi chặng của nó: chặng ngắn thì vài chặng cùng hiện một lúc, đoán theo vị trí cuộn sẽ ghi nhầm chặng sau.
  const shownModule = current && currentVisible ? current.moduleIndex : bannerModule;
  const stage = lessons.filter((item) => item.moduleIndex === shownModule);
  const [w, h] = trail.ratio;
  // Thứ tự khung hình: ảnh gần bài đang học tải ngay, ảnh xa tải khi gần màn hình (lazy của trình duyệt).
  const tileList = Array.from({ length: tiles }, (_, i) => i);
  const tileImage = (eager: boolean) =>
    trail.src ? (
      <img
        src={trail.src}
        srcSet={trail.srcSm ? `${trail.srcSm} 512w, ${trail.src} 2048w` : undefined}
        sizes={zoom ? '(max-width: 639px) 125vw, 100vw' : '100vw'}
        alt=""
        width={w}
        height={h}
        loading={eager ? 'eager' : 'lazy'}
        decoding="async"
        draggable={false}
        // Cao thêm 1px: toạ độ lẻ làm hở một khe mảnh giữa hai ảnh.
        className={`block w-full max-w-none select-none ${horizontal ? 'h-full' : 'h-[calc(100%+1px)]'}`}
      />
    ) : null;

  return (
    <div
      className={horizontal ? 'relative' : 'relative min-h-dvh overflow-clip pt-20 pb-36 sm:pt-12'}
      style={{
        backgroundColor: trail.sky,
        ...(horizontal && trail.src ? { backgroundImage: `url(${JSON.stringify(trail.src)})`, backgroundSize: 'auto 100%', backgroundRepeat: 'repeat-x', backgroundPosition: 'left top' } : {}),
      }}
    >
      <TrailTopBar
        courseTitle={course.title ?? ''}
        stage={shownModule + 1}
        title={stage[0]?.module.title ?? ''}
        done={stage.filter((item) => lessonDone(item.lesson)).length}
        total={stage.length}
        onOpenCourse={() => panelRef.current?.showModal()}
      />

      <div
        ref={scroller}
        // Đi ngang: khung cao vừa màn hình, cuộn ngang; focus được để bàn phím (mũi tên) cuộn.
        tabIndex={horizontal ? 0 : undefined}
        role={horizontal ? 'region' : undefined}
        aria-label={horizontal ? t('trailPath') : undefined}
        className={horizontal ? 'h-dvh min-h-[480px] overflow-x-auto overflow-y-hidden overscroll-x-contain focus-visible:outline-4 focus-visible:-outline-offset-4 focus-visible:outline-site-navy' : undefined}
      >
      <div
        ref={mapRef}
        data-nodes={compact ? 'round' : 'sign'}
        className={horizontal ? 'relative h-full [container-type:size]' : `relative [container-type:inline-size] ${zoom ? 'w-full max-sm:-ml-[12.5%] max-sm:w-[125%]' : 'w-full'}`}
        style={
          {
            aspectRatio: horizontal ? `${w * tiles} / ${h}` : `${w} / ${h * tiles}`,
            '--u': horizontal ? '1cqh' : '1cqi',
            // Cùng công thức với `signWidth` ở layout.ts.
            '--g': 'clamp(114px, calc(var(--u) * 19), 250px)',
          } as React.CSSProperties
        }
      >
        {/* Phần đệm trên và dưới bản đồ nối tiếp bằng chính ảnh tile (ngoài danh sách bài, chỉ để trang trí). */}
        {horizontal
          ? null
          : [-1, tiles].map((tile) => (
              <div key={tile} aria-hidden="true" className="absolute inset-x-0" style={{ top: `${(tile / tiles) * 100}%`, height: `${100 / tiles}%` }}>
                {tileImage(false)}
              </div>
            ))}
        <ol aria-label={horizontal ? undefined : t('trailPath')} className="contents">
          {tileList.map((tile) => (
            <li key={tile} aria-hidden="true" className={horizontal ? 'absolute inset-y-0' : 'absolute inset-x-0'} style={horizontal ? { left: `${(tile / tiles) * 100}%`, width: `${100 / tiles}%` } : { top: `${(tile / tiles) * 100}%`, height: `${100 / tiles}%` }}>
              {tileImage(Math.abs(tile - currentTile) <= 1)}
            </li>
          ))}
          {lessons.map((item, i) => {
            const node = nodes[i];
            if (!node) return null;
            const state = nodeState({
              done: lessonDone(item.lesson),
              isCurrent: item.lesson.id === currentId,
              number: item.number,
              currentNumber: current?.number ?? null,
              activitiesDone: item.lesson.activitiesDone ?? 0,
            });
            const label = nodeLabel(t, item, state, current?.number ?? 1);
            const id = item.lesson.id ?? String(i);
            // Nhãn "Chặng n" ở bên còn trống của bài đầu chặng; bài đang học thì thôi: chỗ đó là của nhân vật, và thanh trên đã ghi chặng.
            const stageStart = i > 0 && lessons[i - 1]!.moduleIndex !== item.moduleIndex && state !== 'current';
            return (
              <li key={id} className="contents">
                {stageStart ? (
                  <span
                    className="pointer-events-none absolute z-[2] rounded-full bg-white/95 px-3 py-1 font-display text-xs font-bold whitespace-nowrap text-site-ink shadow-md"
                    style={{ left: nodeLeft(node.x, horizontal), top: nodeTop(node.y, horizontal), transform: `translate(${node.x > 52 && !horizontal ? 'calc(-100% - var(--g) * 0.32)' : 'calc(var(--g) * 0.32)'}, calc(var(--g) * -0.3))` }}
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
                  compact={compact}
                  horizontal={horizontal}
                  name={compact && !horizontal ? nameSpot(node.x, across, visible) : null}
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
        {showCharacter && currentNode ? (
          <img
            src={character}
            alt=""
            aria-hidden="true"
            draggable={false}
            className="rooms-hop pointer-events-none absolute z-[2] w-[clamp(52px,calc(var(--u)*13),130px)] max-w-none object-contain drop-shadow-[0_8px_12px_rgba(15,23,42,0.28)] select-none"
            style={{
              left: nodeLeft(currentNode.x, horizontal),
              top: nodeTop(currentNode.y, horizontal),
              // `translate` chứ không `transform`: nhịp nhún (`rooms-hop`) ghi đè transform, nhân vật sẽ nằm đè lên nút.
              // Đi ngang thì hai bên là nút bài kế, nên đứng phía trên.
              translate: horizontal ? '-50% calc(-100% - var(--g) * 0.5)' : `${characterLeft ? 'calc(-100% - var(--g) * 0.58)' : 'calc(var(--g) * 0.58)'} -55%`,
            }}
          />
        ) : null}
      </div>
      </div>

      <div className="pointer-events-none fixed inset-x-0 bottom-0 z-20 flex flex-col items-center gap-2 px-3 pb-[max(env(safe-area-inset-bottom),0.75rem)] *:pointer-events-auto">
        {hint ? (
          <p role="status" className="rounded-2xl bg-site-navy px-4 py-2 text-center font-display text-sm font-bold text-white shadow-lg">
            {hint}
          </p>
        ) : null}
        {currentId && !currentVisible ? (
          <button
            type="button"
            onClick={backToCurrent}
            className="inline-flex min-h-12 touch-manipulation items-center gap-2 rounded-full bg-site-navy px-5 font-display text-sm font-bold text-white shadow-lg focus-visible:outline-4 focus-visible:outline-offset-2 focus-visible:outline-site-orange"
          >
            <PlayIcon size={14} />
            {t('trailBackCurrent')}
          </button>
        ) : null}
        {bar}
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
            currentModule={shownModule}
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

/** Chấm của trung tâm có thể ở sát mép: giữ cả nút trong bản đồ, và ở bản đồ ngang (không cuộn dọc) giữ nút khỏi nằm dưới thanh trên hay nút ở đáy. `crowded` tính cùng công thức. */
const inset = `var(--g) * ${NODE_INSET}`;
const nodeLeft = (x: number, horizontal: boolean) => (horizontal ? `${x}%` : `clamp(${inset}, ${x}%, 100% - ${inset})`);
const nodeTop = (y: number, horizontal: boolean) => (horizontal ? `clamp(${TOP_BAR}px + ${inset}, ${y}%, 100% - ${BOTTOM_BAR}px - ${inset})` : `${y}%`);

const NAME_AT = {
  above: 'bottom-[calc(100%+8px)] left-1/2 -translate-x-1/2',
  below: 'top-[calc(100%+10px)] left-1/2 -translate-x-1/2',
  left: 'top-1/2 right-[calc(100%+6px)] -translate-y-1/2',
  right: 'top-1/2 left-[calc(100%+6px)] -translate-y-1/2',
};

function NodeButton({
  ref,
  x,
  y,
  item,
  state,
  selected,
  world,
  compact,
  horizontal,
  name,
  label,
  onPress,
}: {
  ref: (el: HTMLButtonElement | null) => void;
  x: number;
  y: number;
  item: MapLesson;
  state: NodeState;
  selected: boolean;
  world: WorldSlug;
  /** Các chấm quá sát nhau: nút tròn, tên bài chỉ ở bài đang học và bài đang chọn. */
  compact: boolean;
  horizontal: boolean;
  /** Chỗ đặt tên bài của nút tròn khi đi dọc: bên hông (phía dưới là bài kế). */
  name: { side: 'left' | 'right'; width: number } | null;
  label: string;
  onPress: () => void;
}) {
  const { nodeShape: shape, nodeColor: color } = useStudentBrand();
  const score = scoreOf(item.lesson);
  const art = { state, number: item.number, exam: isExam(item.lesson), stars: score === null ? 1 : Math.max(1, starsOf(score)), selected, shape, color };
  const current = state === 'current';
  const size = compact
    ? 'w-[clamp(56px,calc(var(--u)*13),110px)] aspect-square -translate-y-1/2'
    : `aspect-[240/202] -translate-y-[54%] ${current ? 'w-[calc(var(--g)*1.14)]' : 'w-[var(--g)]'}`;
  return (
    <button
      ref={ref}
      type="button"
      onClick={onPress}
      aria-label={label}
      aria-current={current ? 'step' : undefined}
      aria-pressed={selected}
      data-state={state}
      className={`trail-node absolute -translate-x-1/2 touch-manipulation rounded-3xl transition-transform focus-visible:outline-4 focus-visible:outline-offset-4 focus-visible:outline-site-navy active:scale-95 motion-reduce:transition-none ${current || selected ? 'z-[4]' : 'z-[3]'} ${size}`}
      data-lesson={item.lesson.id}
      data-shape={shape ?? undefined}
      // Điện thoại nằm ngang: khung cao hơn màn, cuộn tới bài thì chừa phần hai thanh che.
      style={{ left: nodeLeft(x, horizontal), top: nodeTop(y, horizontal), ...(horizontal ? { scrollMarginTop: TOP_BAR, scrollMarginBottom: BOTTOM_BAR } : {}) }}
    >
      {compact ? <RoundNode {...art} /> : <SignNode {...art} world={world} />}
      {!compact ? (
        <span className="absolute inset-x-[6%] top-[56%] grid h-[33%] place-items-center">
          <span className="line-clamp-2 text-center font-display text-[max(12px,calc(var(--g)*0.09))] leading-[1.15] font-bold text-balance break-words text-white">{item.lesson.title}</span>
        </span>
      ) : current || selected ? (
        <span className={`pointer-events-none absolute w-max rounded-2xl bg-white px-3 py-1 text-center font-display text-[13px] leading-tight font-bold break-words text-site-ink shadow-md ${NAME_AT[name?.side ?? (y > 60 ? 'above' : 'below')]}`} style={{ maxWidth: name?.width ?? 128 }}>
          <span className="line-clamp-2">{item.lesson.title}</span>
        </span>
      ) : null}
    </button>
  );
}

/** Đưa nút vào giữa khung nhìn: đi dọc cuộn trang theo chiều dọc, đi ngang cuộn khung theo chiều ngang (không đụng cuộn dọc của trang). */
function reveal(el: HTMLElement, horizontal: boolean, calm: boolean) {
  el.scrollIntoView(horizontal ? { block: 'nearest', inline: 'center', behavior: calm ? 'auto' : 'smooth' } : { block: 'center', behavior: calm ? 'auto' : 'smooth' });
}
