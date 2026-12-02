'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import type { CSSProperties } from 'react';
import { worldMap, worldMapImg, type WorldInfo } from '@/shared/worlds';
import { ArrowRightIcon, CheckIcon, FlagIcon, PlayIcon } from '../hub/icons';
import { BTN_ORANGE } from '../hub/styles';
import { useStudentProgress } from '../hub/queries';
import { stageCapacity, stageSpots, STONES } from './journey';
import { characterSrc } from './rooms/character';
import { lessonHref, startLabel } from './LessonPreview';
import { isExam, lessonDone, type MapLesson } from './model';

/**
 * Bản đồ thế giới trên máy tính (Figma V1-03): ảnh bản đồ của thế giới chiếm cả màn, mỗi bài của chặng đang xem nằm trên một
 * hòn đá vẽ sẵn trong ảnh (`STONES`), hòn sau bài cuối là rương chặng. Ảnh giữ tỉ lệ 16:9 (khung co theo màn hình) để ô bài
 * luôn trùng đá; phần thừa của màn phủ chính ảnh đó làm mờ. Một màn một chặng, bài rải đều dọc đường (`stageSpots`); chặng
 * nhiều bài dùng thêm điểm giữa hai hòn đá, nhiều hơn nữa thì chia trang. Bấm
 * một ô mở thẻ nhỏ ngay trên ô với nút vào bài. Điện thoại và tablet dọc dùng đường học dọc (`LessonPath`).
 */
export function WorldStage({
  courseId,
  world,
  lessons,
  shownModule,
  page,
  onPage,
  currentId,
  selectedId,
  onSelect,
}: {
  courseId: string;
  world: WorldInfo;
  lessons: MapLesson[];
  shownModule: number;
  page: number;
  onPage: (page: number) => void;
  currentId: string | null;
  selectedId: string | null;
  onSelect: (id: string) => void;
}) {
  const t = useTranslations('student.map');
  // Nhân vật là robot mặc đồ em đã mua (C7), chưa mua thì robot theo bộ đồ của thế giới.
  const character = characterSrc(useStudentProgress().data?.outfit, world.slug);
  const stones = STONES[world.slug];
  const group = lessons.filter((item) => item.moduleIndex === shownModule);
  // Một màn chứa tối đa `capacity` bài (đá và điểm giữa hai hòn), chừa chỗ cuối cho rương (trang cuối) hoặc nút đi tiếp.
  const capacity = stageCapacity(stones);
  const pages = Math.max(1, Math.ceil(group.length / capacity));
  const safePage = Math.min(page, pages - 1);
  const slice = group.slice(safePage * capacity, safePage * capacity + capacity);
  const lastPage = safePage === pages - 1;
  // Rải đều các bài và điểm cuối dọc đường: điểm cuối luôn ở hòn cuối, chặng ít bài không để trống nửa đường.
  const { spots, scale } = stageSpots(stones, slice.length + 1);
  const left = group.filter((item) => !lessonDone(item.lesson)).length;
  // Cỡ theo chiều rộng khung ảnh (`--sw`), để ô và chữ to nhỏ cùng ảnh. Đường càng dày điểm thì ô càng nhỏ (`--ns`).
  const stage: CSSProperties & { '--sw': string; '--ns': number } = { '--sw': 'min(100vw, calc(100dvh * 16 / 9))', '--ns': scale };

  return (
    <div className="fixed inset-0 overflow-hidden bg-[var(--map-bg)]">
      <img src={worldMap(world)} alt="" aria-hidden="true" className="absolute inset-0 size-full scale-110 object-cover opacity-70 blur-2xl" />
      <div style={stage} className="absolute top-1/2 left-1/2 aspect-video w-[var(--sw)] -translate-x-1/2 -translate-y-1/2">
        <img {...worldMapImg(world)} alt="" className="absolute inset-0 size-full select-none" />
        <h2 className="sr-only">{t('module', { n: shownModule + 1, title: group[0]?.module.title ?? '' })}</h2>
        <ol aria-label={t('path')}>
          {slice.map((item, i) => (
            <li key={item.lesson.id}>
              <StageNode
                courseId={courseId}
                item={item}
                at={spots[i]}
                current={item.lesson.id === currentId}
                selected={item.lesson.id === selectedId}
                onSelect={onSelect}
                mascot={character}
                left={left}
              />
            </li>
          ))}
        </ol>
        {lastPage ? (
          <Spot at={spots[slice.length]}>
            <Link
              href="/quests"
              aria-label={t('stageChest')}
              className={`grid size-[calc(var(--sw)*0.05*var(--ns))] place-items-center rounded-full bg-white shadow-[0_5px_0_var(--map-edge)] focus-visible:outline-4 focus-visible:outline-offset-4 focus-visible:outline-site-navy ${
                left === 0 ? '' : 'opacity-80 grayscale'
              }`}
            >
              <img src="/site/chest.webp" alt="" className="size-[78%] object-contain" />
            </Link>
          </Spot>
        ) : (
          <Spot at={spots[slice.length]}>
            <button
              type="button"
              onClick={() => onPage(safePage + 1)}
              className="flex h-[calc(var(--sw)*0.036)] items-center gap-2 rounded-full bg-site-navy px-[calc(var(--sw)*0.012)] font-display text-[calc(var(--sw)*0.011)] font-bold whitespace-nowrap text-white shadow-[0_4px_0_var(--site-edge-ink)] focus-visible:outline-4 focus-visible:outline-offset-4 focus-visible:outline-site-navy"
            >
              {t('nextPage')}
              <ArrowRightIcon size={18} stroke={2.5} />
            </button>
          </Spot>
        )}
        {safePage > 0 ? (
          <Spot at={[stones[0][0], Math.min(stones[0][1] + 9, 95)]}>
            <button
              type="button"
              onClick={() => onPage(safePage - 1)}
              className="rounded-full bg-white px-4 py-2 font-display text-sm font-bold text-site-ink shadow-[0_4px_0_var(--map-soft)] focus-visible:outline-4 focus-visible:outline-offset-4 focus-visible:outline-site-navy"
            >
              {t('prevPage')}
            </button>
          </Spot>
        ) : null}
      </div>
    </div>
  );
}

/** Đặt một phần tử với tâm ở toạ độ phần trăm của ảnh. */
function Spot({ at, children }: { at: readonly [number, number] | undefined; children: React.ReactNode }) {
  if (!at) return null;
  return (
    <div className="absolute -translate-x-1/2 -translate-y-[60%]" style={{ left: `${at[0]}%`, top: `${at[1]}%` }}>
      {children}
    </div>
  );
}

function StageNode({
  courseId,
  item,
  at,
  current,
  selected,
  onSelect,
  mascot,
  left,
}: {
  courseId: string;
  item: MapLesson;
  at: readonly [number, number];
  current: boolean;
  selected: boolean;
  onSelect: (id: string) => void;
  mascot: string;
  left: number;
}) {
  const t = useTranslations('student.map');
  const { lesson, number } = item;
  const done = lessonDone(lesson);
  const exam = isExam(lesson);
  const status = done ? t('nodeDone') : current ? t('nodeCurrent') : t('nodeProgress', { done: lesson.activitiesDone ?? 0, total: lesson.activitiesTotal ?? 0 });
  const face = current
    ? 'size-[calc(var(--sw)*0.058*var(--ns))] border-[calc(var(--sw)*0.004)] bg-site-orange text-white shadow-[0_6px_0_var(--site-orange-edge)] ring-[calc(var(--sw)*0.005)] ring-white/70'
    : done
      ? 'size-[calc(var(--sw)*0.042*var(--ns))] border-[calc(var(--sw)*0.003)] bg-site-cyan text-white shadow-[0_5px_0_var(--site-cyan-edge)]'
      : 'size-[calc(var(--sw)*0.042*var(--ns))] border-[calc(var(--sw)*0.003)] bg-white text-site-ink shadow-[0_5px_0_var(--site-lift)]';
  // Thẻ xem trước: mặc định mở lên trên ô; ô ở mép trên ảnh thì mở xuống, ô sát mép trái phải thì canh theo mép.
  const below = at[1] < 32;
  const align = at[0] < 18 ? 'left-0' : at[0] > 80 ? 'right-0' : 'left-1/2 -translate-x-1/2';

  return (
    <div className="absolute -translate-x-1/2 -translate-y-[60%]" style={{ left: `${at[0]}%`, top: `${at[1]}%`, zIndex: selected ? 30 : current ? 20 : 10 }}>
      <div className="relative">
        <button
          type="button"
          aria-pressed={selected}
          aria-label={`${t('lessonNumber', { n: number })}: ${lesson.title ?? ''}. ${exam ? t('exam') + '. ' : ''}${status}`}
          onClick={() => onSelect(lesson.id ?? '')}
          className={`grid touch-manipulation place-items-center rounded-full border-white font-display text-[calc(var(--sw)*0.016*var(--ns))] font-bold transition-transform duration-[120ms] hover:-translate-y-0.5 active:translate-y-1 motion-reduce:transition-none ${face} ${
            selected ? 'outline-4 outline-offset-4 outline-site-navy' : ''
          } focus-visible:outline-4 focus-visible:outline-offset-4 focus-visible:outline-site-navy`}
        >
          {current ? <PlayIcon size={30} /> : done ? <CheckIcon size={26} stroke={3} /> : exam ? <FlagIcon size={24} /> : <span className="num">{number}</span>}
        </button>

        {current ? (
          <>
            {/* Moov AI mặc đồ của thế giới đứng bên trái ô đang học, kèm lời nhắc còn mấy bài là xong chặng (V1-03). */}
            <span aria-hidden="true" className="pointer-events-none absolute right-full bottom-0 mr-[calc(var(--sw)*0.006)] flex flex-col items-end">
              {/* Thẻ vào bài mở thì ẩn lời nhắc: hai khung chồng lên nhau. */}
              {selected ? null : (
                <span className="mb-1 w-[calc(var(--sw)*0.12)] rounded-2xl bg-white px-3 py-2 font-display text-[calc(var(--sw)*0.0095)] leading-snug font-bold text-site-ink shadow-[0_3px_0_var(--site-lift)]">
                  {left > 1 ? t('stageLeft', { count: left }) : t('stageLastOne')}
                </span>
              )}
              <img src={mascot} alt="" className="h-[calc(var(--sw)*0.085)] w-auto max-w-none object-contain" />
            </span>
            <span
              aria-hidden="true"
              className="absolute top-full left-1/2 mt-2 -translate-x-1/2 rounded-lg bg-site-night/90 px-2.5 py-1 font-display text-[calc(var(--sw)*0.0085)] font-bold whitespace-nowrap text-white"
            >
              {t('lessonTag', { n: number, title: lesson.title ?? '' })}
            </span>
          </>
        ) : null}

        {selected ? (
          <div
            role="dialog"
            aria-label={lesson.title ?? ''}
            className={`absolute ${below ? 'top-full mt-4' : 'bottom-full mb-4'} ${align} w-[280px] rounded-[calc(20px*var(--tenant-radius-scale,1))] border-2 border-site-lift bg-white p-4 text-left shadow-[0_6px_0_var(--site-lift)]`}
          >
            <p className="font-display text-[13px] font-semibold text-site-text-2">{t('previewKicker', { module: item.moduleIndex + 1, n: number })}</p>
            <p className="mt-0.5 line-clamp-2 font-display text-lg leading-tight font-bold text-site-ink">{lesson.title}</p>
            <p className="mt-1 text-sm text-site-text-2">
              {exam ? t('examMinutes', { minutes: lesson.timeLimitMinutes ?? 0 }) : t('activitiesProgress', { done: lesson.activitiesDone ?? 0, total: lesson.activitiesTotal ?? 0 })}
            </p>
            <Link href={lessonHref(courseId, item)} className={`${BTN_ORANGE} mt-3 w-full`}>
              {startLabel(item, t)}
              <PlayIcon size={16} />
            </Link>
          </div>
        ) : null}
      </div>
    </div>
  );
}
