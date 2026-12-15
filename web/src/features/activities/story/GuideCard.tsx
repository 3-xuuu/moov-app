'use client';

/* eslint-disable @next/next/no-img-element -- ảnh ví dụ do giáo viên chọn từ thư viện media (URL ký), không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { BTN_ORANGE } from '@/features/student/ui/hub/styles';
import type { Guide } from '../types';
import { BlockSnapDemo, type SnapBlock } from './BlockSnapDemo';
import { blockGroup, GROUP_COLOR, type BlockGroup, type GuideKind } from './guide';
import { BookOpenIcon, PlayIcon } from './guideIcons';
import { NarratorBubble } from './NarratorBubble';

type Translator = ReturnType<typeof useTranslations>;

/**
 * Tên đọc được của khối trong Bí kíp theo loại bài (i18n sẵn có của trình soạn từng loại). Khối ngoài danh sách dịch (Khối: opcode Scratch hiếm gặp) thì hiện phần sau dấu gạch dưới;
 * Xưởng App `Thành phần.Sự kiện` hiện "Thành phần · Sự kiện".
 */
export function useBlockLabel(kind: GuideKind): (block: string) => string {
  const jr = useTranslations('student.learn.jr.opcode');
  const stage = useTranslations('student.learn.stage.opcode');
  const app = useTranslations('student.learn.appBuilder.type');
  const grid = useTranslations('student.learn.codeGrid.block');
  const pick = (t: Translator, key: string, fallback: string) => (t.has(key) ? t(key) : fallback);
  return (block) => {
    switch (kind) {
      case 'BLOCK_JR':
        return pick(jr, block, block);
      case 'CODE_GRID':
        return pick(grid, block, block);
      case 'BLOCK_STAGE':
        return pick(stage, block, block.split('_').slice(1).join(' ') || block);
      case 'APP_BUILDER': {
        const [type = block, event] = block.split('.');
        return event ? `${pick(app, type, type)} · ${event}` : pick(app, type, type);
      }
    }
  };
}

/** Một chip khối: chấm và viền theo màu nhóm, chữ mực navy trên nền nhạt (đạt AA); tên khối là chữ nên màu chỉ là điểm nhấn. */
export function BlockChip({ label, group }: { label: string; group: BlockGroup }) {
  const color = GROUP_COLOR[group];
  return (
    <li
      style={{ borderColor: color, backgroundColor: `color-mix(in srgb, ${color} 14%, white)` }}
      className="inline-flex min-h-10 items-center gap-2 rounded-xl border-2 px-3 py-1.5 font-display text-base font-bold text-site-ink"
    >
      <span aria-hidden="true" className="size-3 shrink-0 rounded-full" style={{ backgroundColor: color }} />
      {label}
    </li>
  );
}

/**
 * Thân của Bí kíp (dùng cả ở thẻ "Bí kíp" trước bài lẫn bậc 1 của thang gợi ý): robot nói `guide.say` (có loa khi bài bật đọc to), chip các khối cần dùng, rồi ví dụ: ảnh `demoUrl` nếu giáo viên
 * đã chọn, không thì khối ghép lần lượt (`BlockSnapDemo`).
 */
export function GuideBody({ guide, kind, id }: { guide: Guide; kind: GuideKind; id: string }) {
  const t = useTranslations('student.guide');
  const label = useBlockLabel(kind);
  const blocks: SnapBlock[] = guide.blocks.map((block) => ({ key: block, label: label(block), group: blockGroup(kind, block) }));
  return (
    <div className="flex flex-col gap-5">
      <NarratorBubble id={`guide-${id}`} narration={{ text: guide.say, mood: 'EXCITED', speak: guide.speak, lang: guide.lang, audioUrl: guide.audioUrl, autoplay: guide.autoplay }} />
      {blocks.length > 0 || guide.demoUrl ? (
        <div className="grid gap-5 md:grid-cols-2 md:items-start">
          {blocks.length > 0 ? (
            <section aria-labelledby={`guide-blocks-${id}`}>
              <h3 id={`guide-blocks-${id}`} className="font-display text-lg font-bold text-site-ink">
                {t('blocks')}
              </h3>
              <ul className="mt-2 flex flex-wrap gap-2">
                {blocks.map((block) => (
                  <BlockChip key={block.key} label={block.label} group={block.group} />
                ))}
              </ul>
            </section>
          ) : null}
          <section aria-labelledby={`guide-demo-${id}`} className={blocks.length === 0 ? 'md:col-span-2' : undefined}>
            <h3 id={`guide-demo-${id}`} className="font-display text-lg font-bold text-site-ink">
              {t('demo')}
            </h3>
            <div className="mt-2 rounded-2xl border-2 border-site-line bg-site-paper-2 p-3">
              {guide.demoUrl ? <img src={guide.demoUrl} alt={t('demoAlt')} className="mx-auto max-h-64 w-auto max-w-full rounded-xl" /> : <BlockSnapDemo blocks={blocks} label={t('demoLabel')} />}
            </div>
          </section>
        </div>
      ) : null}
    </div>
  );
}

/**
 * Thẻ "Bí kíp" hiện TRƯỚC bài thực hành (Nhóm 13): đọc lướt vài giây rồi bấm "Bắt đầu làm" (nút 56px) để vào trình soạn. Nền trắng viền màu thế giới (như bong bóng robot); không đặt chữ lên ảnh.
 */
export function GuideCard({ guide, kind, id, onStart }: { guide: Guide; kind: GuideKind; id: string; onStart: () => void }) {
  const t = useTranslations('student.guide');
  return (
    <section aria-labelledby={`guide-title-${id}`} className="mx-auto flex w-full max-w-[920px] flex-col gap-5 rounded-3xl border-2 border-[var(--map-main,var(--site-cyan-ink))] bg-white p-4 shadow-[0_4px_0_var(--map-edge,var(--site-lift))] sm:p-7">
      <h2 id={`guide-title-${id}`} className="flex items-center gap-2 font-display text-2xl font-bold text-site-ink">
        <span className="grid size-10 place-items-center rounded-full bg-site-cyan-soft text-site-cyan-ink">
          <BookOpenIcon />
        </span>
        {t('title')}
      </h2>
      <GuideBody guide={guide} kind={kind} id={id} />
      <button type="button" onClick={onStart} className={`${BTN_ORANGE} w-full sm:w-auto sm:self-end sm:min-w-64`}>
        {t('start')}
        <PlayIcon />
      </button>
    </section>
  );
}
