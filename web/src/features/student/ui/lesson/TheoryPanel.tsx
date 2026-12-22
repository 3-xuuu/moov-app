'use client';

import { useTranslations } from 'next-intl';
import { useMemo } from 'react';
import { BlockView } from '@/features/activities/BlockView';
import { isStory } from '@/features/activities/story/scenes';
import { parseActivity } from '@/features/activities/types';
import { FOCUS } from '../hub/styles';

type Item = { id?: string; title?: string; type?: string; content?: unknown };

/** Các bài lý thuyết (CONTENT, không phải truyện dẫn) của bài học, theo thứ tự: dùng cho nút "Xem lý thuyết" khi em đang làm bài thực hành. */
export function theoryOf(activities: Item[]) {
  const out: { id: string; title: string; blocks: NonNullable<ReturnType<typeof contentBlocks>> }[] = [];
  for (const activity of activities) {
    if (activity.type !== 'CONTENT') continue;
    const blocks = contentBlocks(activity);
    if (blocks) out.push({ id: activity.id ?? activity.title ?? String(out.length), title: activity.title ?? '', blocks });
  }
  return out;
}

function contentBlocks(activity: Item) {
  const parsed = parseActivity(activity.type, activity.content);
  if (!parsed || parsed.type !== 'CONTENT' || isStory(parsed.blocks)) return null;
  return parsed.blocks;
}

/**
 * Ngăn kéo bên phải để xem lại lý thuyết ngay khi đang làm bài thực hành (vừa làm vừa đọc, không rời khung làm bài).
 * Màn từ 1280 px: trang nhường chỗ cho ngăn (xem `LessonScreen`); màn hẹp: ngăn phủ lên bên phải, bấm Đóng để quay lại.
 */
export function TheoryPanel({ items, onClose }: { items: ReturnType<typeof theoryOf>; onClose: () => void }) {
  const t = useTranslations('student.learn');
  const body = useMemo(
    () =>
      items.map((item) => (
        <section key={item.id} className="flex flex-col gap-3 border-b border-control pb-5 last:border-b-0">
          <h3 className="font-display text-base font-bold text-site-ink">{item.title}</h3>
          <BlockView blocks={item.blocks} />
        </section>
      )),
    [items],
  );
  return (
    <aside
      aria-label={t('theoryTitle')}
      className="fixed top-[var(--lesson-header,4.25rem)] right-0 bottom-[var(--action-bar,0px)] z-30 flex w-[min(420px,92vw)] flex-col border-l-2 border-site-lift bg-white shadow-[-6px_0_18px_rgba(11,31,68,0.12)] xl:shadow-none"
    >
      <div className="flex shrink-0 items-center justify-between gap-2 border-b border-control px-4 py-2.5">
        <p className="font-display text-base font-bold text-site-ink">{t('theoryTitle')}</p>
        <button type="button" onClick={onClose} className={`min-h-11 rounded-xl px-3 text-sm font-bold text-site-text-2 hover:bg-site-paper-2 ${FOCUS}`}>
          {t('theoryClose')}
        </button>
      </div>
      <div data-lookup-scope className="flex min-h-0 flex-1 flex-col gap-5 overflow-y-auto px-4 py-4">{body}</div>
    </aside>
  );
}
