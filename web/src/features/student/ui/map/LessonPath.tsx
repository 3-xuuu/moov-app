'use client';

import { useTranslations } from 'next-intl';
import type { CSSProperties } from 'react';
import { CheckIcon, FlagIcon, PlayIcon } from '../hub/icons';
import { isExam, lessonDone, zigzag, type MapLesson } from './model';

/**
 * Con đường các bài học trên nền bản đồ (V1-03 máy tính, V3-08 điện thoại). Mỗi chặng (module) mở đầu bằng một nhãn, rồi
 * các điểm bài uốn lượn. Bấm một điểm là chọn bài để xem trước (V1-04): khung xem trước có nút vào bài. Không khoá bài: api
 * cho học bài nào cũng được, nên chặng sau chỉ khác màu nhãn, không có ổ khoá như Figma.
 */
export function LessonPath({
  lessons,
  currentId,
  selectedId,
  onSelect,
}: {
  lessons: MapLesson[];
  currentId: string | null;
  selectedId: string | null;
  onSelect: (id: string) => void;
}) {
  const t = useTranslations('student.map');
  const modules: MapLesson[][] = [];
  for (const item of lessons) {
    const last = modules[modules.length - 1];
    if (last && last[0].moduleIndex === item.moduleIndex) last.push(item);
    else modules.push([item]);
  }
  const currentModule = lessons.find((item) => item.lesson.id === currentId)?.moduleIndex ?? -1;

  return (
    <ol aria-label={t('path')} className="flex flex-col gap-10 py-6 lg:py-10">
      {modules.map((group) => {
        const stage = group[0].module;
        const index = group[0].moduleIndex;
        const done = group.every((item) => lessonDone(item.lesson));
        const tone = done ? 'bg-site-green' : index === currentModule ? 'bg-site-navy' : 'bg-site-text-2';
        return (
          <li key={stage.id} id={`module-${stage.id}`} className="scroll-mt-28 flex flex-col items-center">
            <h2 className={`flex max-w-full items-center gap-2 rounded-xl px-4 py-2 font-display text-base font-bold text-white shadow-[0_4px_0_var(--site-edge-ink)] ${tone}`}>
              {done ? <CheckIcon size={16} /> : null}
              <span className="truncate">{t('module', { n: index + 1, title: stage.title ?? '' })}</span>
            </h2>
            <ol className="mt-6 flex w-full flex-col items-center gap-5">
              {group.map((item) => (
                <li key={item.lesson.id} className="flex w-full justify-center">
                  <LessonNode item={item} current={item.lesson.id === currentId} selected={item.lesson.id === selectedId} onSelect={onSelect} />
                </li>
              ))}
            </ol>
          </li>
        );
      })}
    </ol>
  );
}

function LessonNode({ item, current, selected, onSelect }: { item: MapLesson; current: boolean; selected: boolean; onSelect: (id: string) => void }) {
  const t = useTranslations('student.map');
  const { lesson, number } = item;
  const done = lessonDone(lesson);
  const exam = isExam(lesson);
  const status = done ? t('nodeDone') : current ? t('nodeCurrent') : t('nodeProgress', { done: lesson.activitiesDone ?? 0, total: lesson.activitiesTotal ?? 0 });
  // Độ lệch ngang: 70px ở điện thoại, 120px ở máy tính (CSS variable để một class dùng cho cả hai cỡ).
  const style: CSSProperties & { '--dx': number } = { '--dx': zigzag(number - 1) };

  const face = current
    ? 'size-[96px] border-[6px] bg-site-orange text-site-night lg:size-[104px]'
    : done
      ? 'size-[72px] border-4 bg-site-cyan text-white'
      : 'size-[72px] border-4 bg-white text-site-ink';

  return (
    <div style={style} className="relative flex translate-x-[calc(var(--dx)*70px)] items-center lg:translate-x-[calc(var(--dx)*120px)]">
      <button
        type="button"
        aria-pressed={selected}
        aria-label={`${t('lessonNumber', { n: number })}: ${lesson.title ?? ''}. ${exam ? t('exam') + '. ' : ''}${status}`}
        onClick={() => onSelect(lesson.id ?? '')}
        className={`grid touch-manipulation place-items-center rounded-full border-white font-display text-2xl font-bold shadow-[0_6px_0_var(--site-edge-ink)] transition-transform duration-[120ms] active:translate-y-1 active:shadow-[0_2px_0_var(--site-edge-ink)] motion-reduce:transition-none ${face} ${
          selected ? 'outline-4 outline-offset-4 outline-site-navy' : ''
        } focus-visible:outline-4 focus-visible:outline-offset-4 focus-visible:outline-site-navy`}
      >
        {current ? <PlayIcon size={34} /> : done ? <CheckIcon size={30} /> : exam ? <FlagIcon size={28} /> : <span className="num">{number}</span>}
      </button>
      {current ? (
        <span aria-hidden="true" className="absolute left-full ml-3 hidden max-w-[16rem] truncate rounded-xl bg-site-night px-3 py-1.5 font-display text-sm font-bold text-white lg:block">
          {t('lessonTag', { n: number, title: lesson.title ?? '' })}
        </span>
      ) : null}
    </div>
  );
}
