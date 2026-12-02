'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import type { CSSProperties } from 'react';
import { planetImage, type WorldInfo } from '@/shared/worlds';
import { CheckIcon, FlagIcon, PlayIcon, StarIcon } from '../hub/icons';
import { useStudentProgress } from '../hub/queries';
import { goalImage, JOURNEY, mascotImage, SHAPE_CLASS, type NodeShape } from './journey';
import { characterSrc } from './rooms/character';
import { isExam, lessonDone, zigzag, type MapLesson } from './model';

/** Cỡ các điểm trên đường (px) và khoảng cách giữa chúng. Đường nối tính từ đây nên đổi số thì đổi cả class của điểm. */
const NODE = 76;
const CURRENT = 92;
const CHEST = 64;
const GAP = 26;
/** Độ lệch ngang tối đa của zigzag (px). Cột đường chỉ rộng khoảng 420px nên cùng một số cho mọi cỡ màn hình. */
const AMP = 64;

/**
 * Đường học kiểu Duolingo (thay cho ảnh bản đồ, nền phẳng theo màu thế giới): mỗi chặng (module) là một thanh màu đặc, dưới nó các bài uốn lượn trên một
 * con đường nối liền. Phần đã đi tô màu của thế giới, phần chưa đi màu nhạt. Bài đang học nổi bật (vòng tiến độ, bóng "Bài N
 * nè!", robot), cuối chặng là rương chặng (nhận ở Nhiệm vụ). Bấm một điểm là chọn bài để xem trước (V1-04). Không khoá bài:
 * api cho học bài nào cũng được, nên bài chưa tới chỉ nhạt hơn, không có ổ khoá.
 */
export function LessonPath({
  lessons,
  world,
  currentId,
  selectedId,
  onSelect,
}: {
  lessons: MapLesson[];
  world: WorldInfo;
  currentId: string | null;
  selectedId: string | null;
  onSelect: (id: string) => void;
}) {
  const t = useTranslations('student.map');
  // Nhân vật ở bài đang học (chỉ nút bài đang học vẽ nó): robot mặc đồ em đã mua (C7). Robot trang trí ở các chặng khác giữ bộ đồ của thế giới.
  const character = characterSrc(useStudentProgress().data?.outfit, world.slug);
  const modules: MapLesson[][] = [];
  for (const item of lessons) {
    const last = modules[modules.length - 1];
    if (last && last[0].moduleIndex === item.moduleIndex) last.push(item);
    else modules.push([item]);
  }
  const currentModule = lessons.find((item) => item.lesson.id === currentId)?.moduleIndex ?? -1;

  return (
    <ol aria-label={t('path')} className="mx-auto flex w-full max-w-[440px] flex-col gap-10 py-6 lg:py-10">
      {modules.map((group, groupIndex) => {
        const stage = group[0].module;
        const index = group[0].moduleIndex;
        const done = group.every((item) => lessonDone(item.lesson));
        const finished = group.filter((item) => lessonDone(item.lesson)).length;
        const state = done ? 'done' : index === currentModule ? 'current' : 'later';
        return (
          <li key={stage.id} id={`module-${stage.id}`} className="relative scroll-mt-28">
            <StageBanner title={stage.title ?? ''} number={index + 1} finished={finished} total={group.length} state={state} world={world} />
            <div className="relative mt-8">
              {/* Moov AI mặc đồ của thế giới đứng ở phía trống cạnh đường, đổi bên mỗi chặng. Chặng đang học đã có Moov AI cạnh bài
                  đang học nên không thêm; chặng đã xong thì Moov AI ăn mừng. Chỉ trang trí. */}
              {state === 'current' ? null : (
                <img
                  src={state === 'done' ? '/site/mascot-celebrate.webp' : mascotImage(world.slug)}
                  alt=""
                  aria-hidden="true"
                  width={96}
                  height={120}
                  loading="lazy"
                  className={`pointer-events-none absolute top-[22%] h-[104px] w-auto max-w-none object-contain select-none min-[440px]:h-[124px] ${groupIndex % 2 === 0 ? 'left-0' : 'right-0'}`}
                />
              )}
              <Trail group={group} currentId={currentId} />
              <ol className="relative flex w-full flex-col items-center" style={{ gap: GAP }}>
                {group.map((item) => (
                  <li key={item.lesson.id} className="flex w-full justify-center">
                    <LessonNode item={item} shape={JOURNEY[world.slug].shape} mascot={character} current={item.lesson.id === currentId} selected={item.lesson.id === selectedId} onSelect={onSelect} />
                  </li>
                ))}
                <li className="flex w-full justify-center">
                  <ChestNode x={zigzag(group[group.length - 1].number)} done={done} />
                </li>
              </ol>
            </div>
          </li>
        );
      })}
      <li>
        <Goal world={world} left={lessons.filter((item) => !lessonDone(item.lesson)).length} />
      </li>
    </ol>
  );
}

/**
 * Đích đến của thế giới ở cuối đường (đền, cung điện, kim tự tháp...): cho em thấy mình đang đi tới đâu. Còn bài thì mờ và
 * ghi còn bao nhiêu bài; học xong cả khoá thì sáng lên, có robot ăn mừng.
 */
function Goal({ world, left }: { world: WorldInfo; left: number }) {
  const t = useTranslations('student.map');
  const reached = left === 0;
  const name = t(`goal.${world.slug}`);
  return (
    <section aria-label={t('goalTitle', { goal: name })} className="flex flex-col items-center pt-2 text-center">
      <span aria-hidden="true" className="h-10 w-4 rounded-full bg-[var(--map-soft)]" />
      <div className="relative mt-3">
        <img
          src={goalImage(world.slug)}
          alt=""
          width={168}
          height={168}
          loading="lazy"
          className={`size-[168px] rounded-[calc(32px*var(--tenant-radius-scale,1))] border-[6px] border-white object-cover shadow-[0_7px_0_var(--map-edge)] ${reached ? '' : 'opacity-70 grayscale-[60%]'}`}
        />
        {reached ? (
          <img src="/site/mascot-celebrate.webp" alt="" aria-hidden="true" width={84} height={84} className="absolute -right-14 -bottom-2 size-[84px] max-w-none object-contain" />
        ) : null}
      </div>
      <p className="mt-4 font-display text-[13px] font-semibold text-site-text-2">{t('goalKicker')}</p>
      <h2 className="font-display text-2xl leading-tight font-bold text-site-ink">{name}</h2>
      <p className={`mt-1 font-display text-base font-bold ${reached ? 'text-site-green' : 'text-[var(--map-main)]'}`}>
        {reached ? t('goalReached') : t('goalLeft', { count: left })}
      </p>
    </section>
  );
}

/** Thanh đầu chặng: màu xanh lá khi xong, màu thế giới khi đang học, xám khi chưa tới. */
function StageBanner({ title, number, finished, total, state, world }: { title: string; number: number; finished: number; total: number; state: 'done' | 'current' | 'later'; world: WorldInfo }) {
  const t = useTranslations('student.map');
  // Xong: màu nhạt của thế giới kèm dấu tích; đang học: màu đặc của thế giới; chưa tới: trắng. Ba trạng thái khác nhau cả ở
  // thế giới có màu chính xanh lá (rừng), nơi "xanh lá = xong" sẽ trùng với "đang học".
  const tone =
    state === 'done'
      ? 'bg-[var(--map-soft)] text-site-ink shadow-[0_5px_0_var(--map-main)]'
      : state === 'current'
        ? 'bg-[var(--map-main)] text-white shadow-[0_5px_0_var(--map-edge)]'
        : 'bg-white text-site-text-2 shadow-[0_5px_0_var(--map-soft)]';
  const sub = state === 'current' ? 'text-white/90' : 'text-site-text-2';
  const chip = state === 'current' ? 'bg-black/20' : 'bg-black/8';
  return (
    <h2 className={`flex items-center gap-3 rounded-[calc(20px*var(--tenant-radius-scale,1))] py-3 pr-3 pl-5 ${tone}`}>
      <span className="min-w-0 flex-1">
        <span className={`flex items-center gap-1.5 font-display text-[13px] font-semibold ${sub}`}>
          {state === 'done' ? <CheckIcon size={14} stroke={3} /> : null}
          {t('stage', { n: number })}
        </span>
        <span className="block truncate font-display text-xl leading-tight font-bold">{title}</span>
      </span>
      <span className={`num shrink-0 rounded-xl px-2.5 py-1 font-display text-sm font-bold ${chip}`} aria-label={t('stageProgress', { done: finished, total })}>
        {finished}/{total}
      </span>
      <img src={planetImage(world)} alt="" aria-hidden="true" width={48} height={48} className="size-12 shrink-0 object-contain" />
    </h2>
  );
}

/**
 * Đường nối các điểm của một chặng, vẽ sau lưng các điểm. Toạ độ từ cỡ cố định của điểm và độ lệch zigzag, gốc ở giữa chiều
 * ngang: SVG rộng 1px đặt ở giữa, `overflow-visible` để nét vẽ sang hai bên (rộng 0 thì trình duyệt không vẽ). Mỗi đoạn là
 * một nét riêng: đoạn đi ra từ bài đã xong tô màu thế giới, các đoạn còn lại màu nhạt.
 */
function Trail({ group, currentId }: { group: MapLesson[]; currentId: string | null }) {
  const points: { x: number; y: number; walked: boolean }[] = [];
  let y = 0;
  for (const item of group) {
    const d = item.lesson.id === currentId ? CURRENT : NODE;
    points.push({ x: zigzag(item.number - 1) * AMP, y: y + d / 2, walked: lessonDone(item.lesson) });
    y += d + GAP;
  }
  points.push({ x: zigzag(group[group.length - 1].number) * AMP, y: y + CHEST / 2, walked: false });
  const height = y + CHEST;
  return (
    <svg aria-hidden="true" width="1" height={height} className="pointer-events-none absolute top-0 left-1/2 overflow-visible">
      {points.slice(1).map((to, i) => {
        const from = points[i];
        const mid = (from.y + to.y) / 2;
        const d = `M ${from.x} ${from.y} C ${from.x} ${mid} ${to.x} ${mid} ${to.x} ${to.y}`;
        return (
          <g key={i} fill="none" strokeLinecap="round">
            <path d={d} strokeWidth="16" style={{ stroke: from.walked ? 'var(--map-main)' : 'var(--map-soft)' }} />
          </g>
        );
      })}
    </svg>
  );
}

function LessonNode({ item, shape, mascot, current, selected, onSelect }: { item: MapLesson; shape: NodeShape; mascot: string; current: boolean; selected: boolean; onSelect: (id: string) => void }) {
  const t = useTranslations('student.map');
  const { lesson, number } = item;
  const done = lessonDone(lesson);
  const exam = isExam(lesson);
  const status = done ? t('nodeDone') : current ? t('nodeCurrent') : t('nodeProgress', { done: lesson.activitiesDone ?? 0, total: lesson.activitiesTotal ?? 0 });
  const dx = zigzag(number - 1);
  const percent = Math.round(((lesson.activitiesDone ?? 0) / Math.max(lesson.activitiesTotal ?? 0, 1)) * 100);
  const style: CSSProperties & { '--dx': number; '--p': number } = { '--dx': dx, '--p': percent };

  // Ô có hình theo thế giới (`journey.ts`). Gờ dưới là `drop-shadow` ở nút, mặt ô là lớp con có hình: `clip-path` cắt mất
  // `box-shadow` nên gờ phải nằm ở lớp cha để bám theo hình.
  const face = current ? 'bg-site-orange' : done ? 'bg-[var(--map-main)]' : 'bg-white';
  const ink = current ? 'text-site-night' : done ? 'text-white' : 'text-site-text-2';
  const edge = current ? 'var(--site-orange-edge)' : done ? 'var(--map-edge)' : 'var(--map-soft)';
  const nodeStyle: CSSProperties & { '--edge': string } = { '--edge': edge };
  const button = (
    <button
      type="button"
      aria-pressed={selected}
      aria-label={`${t('lessonNumber', { n: number })}: ${lesson.title ?? ''}. ${exam ? t('exam') + '. ' : ''}${status}`}
      onClick={() => onSelect(lesson.id ?? '')}
      style={nodeStyle}
      className={`relative grid size-[76px] touch-manipulation place-items-center rounded-full font-display text-2xl font-bold [filter:drop-shadow(0_6px_0_var(--edge))] transition-transform duration-[120ms] active:translate-y-1 active:[filter:drop-shadow(0_2px_0_var(--edge))] motion-reduce:transition-none ${ink} ${
        selected ? 'outline-4 outline-offset-4 outline-site-navy' : ''
      } focus-visible:outline-4 focus-visible:outline-offset-4 focus-visible:outline-site-navy`}
    >
      {shape === 'planet' ? (
        <span aria-hidden="true" className="absolute top-1/2 -right-3 -left-3 h-5 -translate-y-1/2 -rotate-12 rounded-[50%] border-4 border-[var(--edge)]" />
      ) : null}
      <span aria-hidden="true" className={`absolute inset-0 ${face} ${SHAPE_CLASS[shape]}`} />
      {shape === 'bubble' ? <span aria-hidden="true" className="absolute top-[14%] left-[22%] h-3 w-5 -rotate-30 rounded-full bg-white/60" /> : null}
      <span className="relative">
        {current ? <PlayIcon size={32} /> : done ? <StarIcon size={30} className="fill-current" /> : exam ? <FlagIcon size={28} /> : <span className="num">{number}</span>}
      </span>
    </button>
  );

  return (
    <div style={style} className="relative flex translate-x-[calc(var(--dx)*64px)] items-center">
      {current ? (
        // Vòng tiến độ của bài đang học: phần đã làm màu thế giới, phần còn lại màu nhạt.
        <span className="grid size-[92px] place-items-center rounded-full [background:conic-gradient(var(--map-main)_calc(var(--p)*1%),var(--map-soft)_0)]">
          <span className="grid size-[84px] place-items-center rounded-full bg-[var(--map-bg)]">{button}</span>
        </span>
      ) : (
        button
      )}
      {current ? (
        <>
          <span
            aria-hidden="true"
            className="pointer-events-none absolute -top-11 left-1/2 -translate-x-1/2 animate-bounce whitespace-nowrap rounded-2xl bg-white px-3 py-1.5 font-display text-sm font-bold text-site-ink shadow-[0_3px_0_var(--map-soft)] motion-reduce:animate-none"
          >
            {t('lessonBubble', { n: number })}
            <span className="absolute -bottom-1.5 left-1/2 size-3 -translate-x-1/2 rotate-45 bg-white" />
          </span>
          {/* Moov AI mặc đồ của thế giới đứng cạnh điểm đang học, phía còn chỗ. */}
          <span aria-hidden="true" className={`pointer-events-none absolute bottom-0 ${dx > 0 ? 'right-full mr-2' : 'left-full ml-2'}`}>
            {/* `max-w-none`: khung absolute ở mép nút không có chiều rộng, `max-width: 100%` của Tailwind sẽ ép ảnh về 0. */}
            <img src={mascot} alt="" width={72} height={96} className="h-24 w-auto max-w-none object-contain" />
          </span>
        </>
      ) : null}
    </div>
  );
}

/** Rương cuối chặng: dẫn tới Nhiệm vụ, nơi nhận rương chặng. Mờ khi chặng chưa xong. */
function ChestNode({ x, done }: { x: number; done: boolean }) {
  const t = useTranslations('student.map');
  const style: CSSProperties & { '--dx': number } = { '--dx': x };
  return (
    <Link
      href="/quests"
      style={style}
      aria-label={t('stageChest')}
      className={`relative grid size-16 translate-x-[calc(var(--dx)*64px)] place-items-center rounded-full bg-white shadow-[0_5px_0_var(--map-soft)] focus-visible:outline-4 focus-visible:outline-offset-4 focus-visible:outline-site-navy ${done ? '' : 'opacity-60 grayscale'}`}
    >
      <img src="/site/chest.webp" alt="" width={44} height={44} className="size-11 object-contain" />
    </Link>
  );
}
