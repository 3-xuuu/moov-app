'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useCallback, useEffect, useRef, useState, type CSSProperties } from 'react';
import type { WorldSlug } from '@/shared/worlds';
import { sfx } from '../../fx/sfx';
import { CheckIcon, FlagIcon, PlayIcon, StarIcon } from '../../hub/icons';
import { useStudentProgress } from '../../hub/queries';
import { isExam, lessonDone, type MapLesson } from '../model';
import { characterSrc } from './character';
import { foundItems, useCollectibles, useFindCollectible } from './collectibles';
import { placeLessons, type Placement } from './layout';
import { ROOM_H, ROOM_W, type RoomSpec, type Scene, type SceneObject } from './scenes';
import { useFitScale, useNearViewport } from './useFitScale';

const NODE = 64;

/**
 * Bản đồ phòng (C7), điện thoại: cuộn dọc từ cổng lên đỉnh tháp. Mỗi chặng là một phòng (nhiều bài hơn chỗ thì nối thêm đoạn), có nền nhiều lớp, đồ vật chuyển động (chạm thì nảy và có tiếng), các
 * bài trên đường uốn lượn và rương cuối chặng. Phòng của chặng chưa tới phủ sương và có khoá; học xong chặng trước thì sương tan. Nhân vật là robot mặc đồ em đã mua, đứng ở bài đang học và đi
 * tới bài kế khi vừa học xong (CSS `offset-path`). Mỗi phòng đã mở giấu một món sưu tầm: chạm đúng đồ vật thì tìm thấy (album ở Hồ sơ). Chỉ CSS keyframes và IntersectionObserver; `prefers-reduced-motion`
 * tắt chuyển động. Phòng ở xa màn hình chưa tải ảnh nền.
 */
export function RoomsPath({
  scene,
  lessons,
  world,
  courseId,
  currentId,
  selectedId,
  onSelect,
}: {
  scene: Scene;
  lessons: MapLesson[];
  world: WorldSlug;
  courseId: string;
  currentId: string | null;
  selectedId: string | null;
  onSelect: (id: string) => void;
}) {
  const t = useTranslations('student.map');
  const progress = useStudentProgress();
  const albums = useCollectibles();
  const found = foundItems(albums.data, world);
  const character = characterSrc(progress.data?.outfit, world);
  const modules: MapLesson[][] = [];
  for (const item of lessons) {
    const last = modules[modules.length - 1];
    if (last && last[0].moduleIndex === item.moduleIndex) last.push(item);
    else modules.push([item]);
  }
  const placements = placeLessons(modules, scene.rooms.length);
  const currentModule = lessons.find((item) => item.lesson.id === currentId)?.moduleIndex ?? Number.POSITIVE_INFINITY;
  const previous = usePreviousCurrent(courseId, currentId);
  const [toast, setToast] = useState<string | null>(null);
  const toastTimer = useRef<number | undefined>(undefined);
  // Thông báo "Em tìm thấy ...": món sau thay món trước và tự tắt sau 3,2 giây TÍNH TỪ LẦN BÁO CUỐI (không để đồng hồ của lần trước tắt nhầm thông báo mới).
  const showToast = useCallback((message: string | null) => {
    window.clearTimeout(toastTimer.current);
    setToast(message);
    if (message) toastTimer.current = window.setTimeout(() => setToast(null), 3200);
  }, []);
  useEffect(() => () => window.clearTimeout(toastTimer.current), []);
  const [listRef, scale, measured] = useFitScale<HTMLOListElement>(ROOM_W);
  // Mở bản đồ thì cuộn tới phòng có bài đang học, SAU khi đã đo bề ngang (các phòng đã co đúng cỡ), một lần.
  const scrolled = useRef(false);
  const currentPlacement = placements.find((placement) => placement.lessons.some((item) => item.lesson.id === currentId));
  const currentKey = currentPlacement?.key;
  useEffect(() => {
    if (!measured || scrolled.current || !currentKey) return;
    scrolled.current = true;
    requestAnimationFrame(() => document.getElementById(`room-${currentKey}`)?.scrollIntoView({ block: 'center' }));
  }, [measured, currentKey]);

  return (
    <div className="relative">
      <ol ref={listRef} aria-label={t('path')} className="mx-auto flex w-full max-w-[440px] flex-col-reverse py-4">
        {placements.map((placement) => (
          <RoomView
            key={placement.key}
            placement={placement}
            spec={scene.rooms[placement.roomIndex]}
            // Chặng chưa tới (sau chặng của bài đang học) mà em CHƯA làm bài nào thì phòng khoá. Đã có bài làm (làm lệch thứ tự, hay thầy cô thêm bài vào chặng trước) thì phòng mở: em vẫn vào ôn được,
            // như ở đường học và bản đồ máy tính (api không khoá bài). Học hết khoá (không còn bài đang học) thì mở hết.
            locked={currentId !== null && placement.moduleIndex > currentModule && !placement.lessons.some((item) => (item.lesson.activitiesDone ?? 0) > 0)}
            current={placement.lessons.some((item) => item.lesson.id === currentId)}
            scale={scale}
            currentId={currentId}
            previousId={previous}
            selectedId={selectedId}
            onSelect={onSelect}
            found={found}
            world={world}
            character={character}
            onFound={showToast}
          />
        ))}
      </ol>
      {toast ? (
        <p role="status" className="fixed inset-x-4 bottom-28 z-30 mx-auto max-w-sm rounded-2xl bg-site-navy px-4 py-3 text-center font-display text-base font-bold text-white shadow-lg">
          {toast}
        </p>
      ) : null}
    </div>
  );
}

/**
 * Bài em đang học TRƯỚC bài hiện tại (nhân vật đi từ đó tới bài hiện tại). Lúc mở bản đồ là bài đang học lần trước (sessionStorage theo khoá); khi bài hiện tại đổi lúc bản đồ vẫn mở (tải lại tiến độ)
 * thì là bài hiện tại cũ. Điều chỉnh state ngay lúc render (không dùng effect) để nhân vật đi đúng một lần cho mỗi lần đổi.
 */
function usePreviousCurrent(courseId: string, currentId: string | null): string | null {
  const key = `moov:map-at:${courseId}`;
  const [state, setState] = useState<{ current: string | null; from: string | null }>(() => {
    let stored: string | null = null;
    try {
      stored = window.sessionStorage.getItem(key);
    } catch {
      stored = null;
    }
    return { current: currentId, from: stored };
  });
  if (state.current !== currentId) setState({ current: currentId, from: state.current });
  useEffect(() => {
    try {
      if (currentId) window.sessionStorage.setItem(key, currentId);
    } catch {
      // sessionStorage bị chặn: bỏ qua, nhân vật chỉ không đi.
    }
  }, [key, currentId]);
  return state.from;
}

type RoomProps = {
  placement: Placement;
  scale: number;
  spec: RoomSpec;
  locked: boolean;
  current: boolean;
  currentId: string | null;
  previousId: string | null;
  selectedId: string | null;
  onSelect: (id: string) => void;
  found: Set<string>;
  world: WorldSlug;
  character: string;
  onFound: (message: string | null) => void;
};

function RoomView({ placement, scale, spec, locked, currentId, previousId, selectedId, onSelect, found, world, character, onFound }: RoomProps) {
  const t = useTranslations('student.map');
  const tRoom = useTranslations('student.map.rooms');
  const [nearRef, near] = useNearViewport<HTMLLIElement>();
  // Đoạn nối thêm của cùng một phòng lật gương để khỏi giống hệt đoạn trước.
  const flip = placement.segment % 2 === 1;
  const mx = (x: number, width = 0) => (flip ? ROOM_W - x - width : x);
  const { lessons } = placement;
  const done = lessons.every((item) => lessonDone(item.lesson));
  const finished = lessons.filter((item) => lessonDone(item.lesson)).length;
  const points = lessons.map((_, i) => spec.slots[i]);
  const trailEnd = placement.endOfModule ? [spec.chest] : [];
  const route = [...points, ...trailEnd].map(([x, y]) => [mx(x), y] as const);

  const currentIndex = lessons.findIndex((item) => item.lesson.id === currentId);
  const fromIndex = previousId && previousId !== currentId ? lessons.findIndex((item) => item.lesson.id === previousId) : -1;

  return (
    <li ref={nearRef} id={`room-${placement.key}`} data-near={near ? 'true' : 'false'} data-locked={locked ? 'true' : 'false'} className="relative" aria-label={tRoom(`names.${spec.id}`)}>
      <div className="relative w-full overflow-hidden" style={{ height: ROOM_H * scale }}>
        <div className="absolute top-0 left-0 origin-top-left" style={{ width: ROOM_W, height: ROOM_H, transform: `scale(${scale})` }}>
          <div className="absolute inset-0" style={{ background: spec.sky }} />
          {near && spec.art ? (
            <img
              src={spec.art.src}
              srcSet={`${spec.art.srcSm} 360w, ${spec.art.src} 720w`}
              sizes="360px"
              alt=""
              aria-hidden="true"
              width={ROOM_W}
              height={ROOM_H}
              className="absolute inset-0 size-full max-w-none object-cover"
              style={{ transform: flip ? 'scaleX(-1)' : undefined }}
            />
          ) : null}
          {near && !spec.art && spec.image ? (
            <div
              aria-hidden="true"
              className="absolute inset-0 opacity-45 mix-blend-multiply"
              style={{ backgroundImage: `url(${spec.image.src})`, backgroundPosition: spec.image.position, backgroundSize: spec.image.size, transform: flip ? 'scaleX(-1)' : undefined }}
            />
          ) : null}
          <div className="absolute inset-0" inert={locked}>
            <Objects spec={spec} mx={mx} found={found} world={world} locked={locked} onFound={onFound} />
            <Trail route={route} walked={lessons.map((item) => lessonDone(item.lesson))} flowTo={lessons.findIndex((item) => item.lesson.id === currentId)} />
            {lessons.map((item, i) => (
              <RoomNode
                key={item.lesson.id}
                index={i}
                locked={locked}
                item={item}
                x={mx(spec.slots[i][0])}
                y={spec.slots[i][1]}
                current={item.lesson.id === currentId}
                selected={item.lesson.id === selectedId}
                onSelect={onSelect}
              />
            ))}
            {placement.endOfModule ? <Chest x={mx(spec.chest[0])} y={spec.chest[1]} done={done} index={lessons.length} /> : null}
            {currentIndex >= 0 ? (
              <Walker
                key={`${previousId ?? ''}-${currentId}`}
                src={character}
                to={[mx(spec.slots[currentIndex][0]), spec.slots[currentIndex][1]]}
                from={fromIndex >= 0 ? [mx(spec.slots[fromIndex][0]), spec.slots[fromIndex][1]] : null}
                side={mx(spec.slots[currentIndex][0]) > ROOM_W / 2 ? 'left' : 'right'}
              />
            ) : null}
          </div>
          {/* Tên chặng và tiến độ ở đầu phòng (đoạn đầu của chặng). Phòng chưa mở: chip có ổ khoá và nói rõ cách mở, không phủ gì lên ảnh phòng (em vẫn thấy cả phòng, chỉ chưa vào được các bài). */}
          {placement.segment === 0 ? (
            <p className="absolute top-3 left-3 flex max-w-[72%] items-center gap-2 rounded-2xl bg-white/95 px-3 py-1.5 font-display text-sm font-bold text-site-ink shadow">
              {locked ? <LockIcon className="rooms-lock size-5 shrink-0 text-site-text-2" /> : null}
              <span className="min-w-0">
                <span className="block text-xs font-semibold text-site-text-2">{locked ? `${t('stage', { n: placement.moduleIndex + 1 })} · ${tRoom('locked')}` : t('stage', { n: placement.moduleIndex + 1 })}</span>
                <span className="block truncate">{lessons[0].module.title}</span>
                {locked ? <span className="block text-xs font-semibold text-site-text-2">{tRoom('lockedHint')}</span> : null}
              </span>
            </p>
          ) : null}
          <span className="num absolute top-3 right-3 rounded-xl bg-white/95 px-2.5 py-1 font-display text-sm font-bold text-site-ink shadow" aria-label={t('stageProgress', { done: finished, total: lessons.length })}>
            {finished}/{lessons.length}
          </span>
          {/* Phòng chưa mở: chỉ một lớp màu phẳng rất nhạt (hạ độ rực của ảnh, không che), mờ dần khi mở chặng. Báo khoá đọc được qua chip tên chặng và ổ khoá trên từng bài. */}
          <div aria-hidden="true" className={`rooms-fog pointer-events-none absolute inset-0 bg-site-night/10 transition-opacity duration-[1400ms] ${locked ? 'opacity-100' : 'opacity-0'}`} />
        </div>
      </div>
    </li>
  );
}

function Objects({ spec, mx, found, world, locked, onFound }: { spec: RoomSpec; mx: (x: number, w?: number) => number; found: Set<string>; world: WorldSlug; locked: boolean; onFound: (m: string | null) => void }) {
  const tRoom = useTranslations('student.map.rooms');
  const tItems = useTranslations('student.collectibles.items');
  const find = useFindCollectible();
  const [bouncing, setBouncing] = useState<string | null>(null);

  function touch(object: SceneObject) {
    setBouncing(null);
    // Khung hình kế tiếp mới gắn lại class để animation chạy lại khi chạm liên tiếp.
    requestAnimationFrame(() => setBouncing(object.id));
    sfx.tap();
    const item = object.collectible;
    if (item && !locked && !found.has(item)) {
      // `mutateAsync`: mỗi lần chạm có kết quả riêng (callback của `mutate` bị bỏ nếu chạm tiếp lúc lượt trước chưa xong).
      void find.mutateAsync({ world, item }).then(
        (result) => {
          if (result.created) {
            sfx.reward();
            onFound(tRoom('found', { name: tItems.has(item) ? tItems(item) : item }));
          }
        },
        () => undefined,
      );
    }
  }

  return (
    <>
      {spec.objects.filter((object) => !spec.art || object.collectible).map((object) => {
        const isFound = !!object.collectible && found.has(object.collectible);
        const style: CSSProperties = { left: mx(object.x, object.w), top: object.y, width: object.w };
        // Chỉ đồ vật giấu món sưu tầm vào được bằng bàn phím và đọc được bằng trình đọc màn hình (kèm tên phòng); đồ vật trang trí khác chỉ để chạm cho vui.
        const reachable = !!object.collectible;
        return (
          <button
            key={object.id}
            type="button"
            tabIndex={reachable ? 0 : -1}
            aria-hidden={reachable ? undefined : true}
            aria-label={reachable ? `${tRoom(`names.${spec.id}`)}: ${tRoom('collectibleObject')}${isFound ? `, ${tRoom('foundAlready')}` : ''}` : undefined}
            onClick={() => touch(object)}
            onAnimationEnd={() => setBouncing((current) => (current === object.id ? null : current))}
            style={style}
            className={`absolute touch-manipulation rounded-full focus-visible:outline-4 focus-visible:outline-offset-2 focus-visible:outline-site-navy ${object.collectible && !isFound ? 'rooms-sparkle' : ''} ${bouncing === object.id ? 'rooms-bounce' : `rooms-${object.motion}`}`}
          >
            <img src={object.src} alt="" width={object.w} height={object.w} loading="lazy" className={`pointer-events-none h-auto w-full object-contain ${isFound ? 'opacity-60 saturate-50' : ''}`} />
            {isFound ? <CheckIcon size={16} stroke={3} className="absolute -right-1 -bottom-1 rounded-full bg-site-green p-0.5 text-white" /> : null}
          </button>
        );
      })}
    </>
  );
}

function Trail({ route, walked, flowTo }: { route: readonly (readonly [number, number])[]; walked: boolean[]; flowTo: number }) {
  return (
    <svg aria-hidden="true" width={ROOM_W} height={ROOM_H} viewBox={`0 0 ${ROOM_W} ${ROOM_H}`} className="pointer-events-none absolute inset-0">
      {route.slice(1).map((to, i) => {
        const from = route[i];
        const mid = (from[1] + to[1]) / 2;
        const d = `M ${from[0]} ${from[1]} C ${from[0]} ${mid} ${to[0]} ${mid} ${to[0]} ${to[1]}`;
        return (
          <g key={i}>
            <path d={d} fill="none" strokeWidth="14" strokeLinecap="round" stroke={walked[i] ? 'var(--map-main)' : 'rgba(255,255,255,0.75)'} />
            {/* Đoạn đường tới bài đang học: vạch trắng chạy dọc đường (tiến về phía trước), chỉ hướng đi tiếp. */}
            {flowTo === i + 1 ? <path d={d} fill="none" strokeWidth="5" strokeLinecap="round" strokeDasharray="2 26" className="rooms-flow" stroke="#fff" /> : null}
          </g>
        );
      })}
    </svg>
  );
}

function RoomNode({ item, x, y, current, selected, onSelect, locked, index }: { item: MapLesson; x: number; y: number; current: boolean; selected: boolean; onSelect: (id: string) => void; locked: boolean; index: number }) {
  const t = useTranslations('student.map');
  const { lesson, number } = item;
  const done = lessonDone(lesson);
  const exam = isExam(lesson);
  const status = done ? t('nodeDone') : current ? t('nodeCurrent') : t('nodeProgress', { done: lesson.activitiesDone ?? 0, total: lesson.activitiesTotal ?? 0 });
  const face = locked ? 'bg-white/90 text-site-text-2' : current ? 'bg-site-orange text-site-night' : done ? 'bg-[var(--map-main)] text-white' : 'bg-white text-site-text-2';
  const edge = locked ? 'var(--map-soft)' : current ? 'var(--site-orange-edge)' : done ? 'var(--map-edge)' : 'var(--map-soft)';
  const state = locked ? 'locked' : current ? 'current' : done ? 'done' : 'open';
  return (
    <button
      type="button"
      aria-pressed={selected}
      aria-label={`${t('lessonNumber', { n: number })}: ${lesson.title ?? ''}. ${exam ? t('exam') + '. ' : ''}${status}`}
      onClick={() => onSelect(lesson.id ?? '')}
      data-state={state}
      style={{ left: x - NODE / 2, top: y - NODE / 2, width: NODE, height: NODE, boxShadow: `0 5px 0 ${edge}`, ['--i' as string]: index }}
      className={`rooms-node absolute z-[2] grid touch-manipulation place-items-center rounded-full font-display text-xl font-bold active:translate-y-[3px] active:shadow-none ${face} ${selected ? 'outline-4 outline-offset-4 outline-site-navy' : ''} focus-visible:outline-4 focus-visible:outline-offset-4 focus-visible:outline-site-navy`}
    >
      {current && !locked ? <span aria-hidden="true" className="rooms-ring pointer-events-none absolute inset-0 rounded-full border-4 border-site-orange" /> : null}
      {locked ? <LockIcon className="size-6" /> : current ? <PlayIcon size={28} /> : done ? <StarIcon size={26} className="rooms-star fill-current" /> : exam ? <FlagIcon size={24} /> : <span className="num">{number}</span>}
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

/** Rương cuối chặng: dẫn tới Nhiệm vụ (nhận rương chặng ở đó). Mờ khi chặng chưa xong. */
function Chest({ x, y, done, index }: { x: number; y: number; done: boolean; index: number }) {
  const t = useTranslations('student.map');
  return (
    <Link
      href="/quests"
      aria-label={t('stageChest')}
      style={{ left: x - 32, top: y - 32, ['--i' as string]: index }}
      className={`rooms-node rooms-chest absolute z-[2] grid size-16 place-items-center rounded-full bg-white shadow-[0_5px_0_var(--map-soft)] focus-visible:outline-4 focus-visible:outline-offset-4 focus-visible:outline-site-navy ${done ? '' : 'opacity-70 grayscale-[40%]'}`}
    >
      <img src="/site/chest.webp" alt="" width={44} height={44} className="size-11 object-contain" />
    </Link>
  );
}

/**
 * Nhân vật đứng cạnh bài đang học. Vừa học xong một bài (`from` là bài đang học lần trước, cùng phòng) thì đi dọc đường từ đó tới bài mới: `offset-path` là đường cong nối hai điểm, `offset-distance`
 * chạy 0 đến 100% (keyframes `rooms-walk`). Không có `from` thì đứng yên ở chỗ đích. `prefers-reduced-motion` bỏ animation (đứng ở đích).
 */
function Walker({ src, to, from, side }: { src: string; to: readonly [number, number]; from: readonly [number, number] | null; side: 'left' | 'right' }) {
  const start = from ?? to;
  const offset = side === 'left' ? -58 : 58;
  const path = `M ${start[0] + offset} ${start[1] + 6} C ${start[0] + offset} ${(start[1] + to[1]) / 2} ${to[0] + offset} ${(start[1] + to[1]) / 2} ${to[0] + offset} ${to[1] + 6}`;
  const style: CSSProperties = { offsetPath: `path('${path}')`, offsetAnchor: '50% 100%', offsetRotate: '0deg', offsetDistance: '100%' };
  return (
    <img
      src={src}
      alt=""
      aria-hidden="true"
      width={72}
      height={96}
      style={style}
      data-walking={from ? 'true' : 'false'}
      className={`pointer-events-none absolute top-0 left-0 z-[3] h-24 w-auto max-w-none object-contain ${from ? 'rooms-walker' : ''}`}
    />
  );
}
