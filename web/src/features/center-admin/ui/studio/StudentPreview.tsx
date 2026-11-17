'use client';

/* eslint-disable @next/next/no-img-element -- bản đồ tĩnh trong public, không qua image optimizer (AGENTS.md, mục Giao diện) */

import { useTranslations } from 'next-intl';
import { worldMapImg, type WorldInfo } from '@/shared/worlds';

/** Vị trí và trạng thái của bốn điểm mẫu trên con đường (Figma V6-02 `.sp-node`): hai xong, một đang học, một chưa tới. */
const NODES = [
  { left: '22%', top: '68%', state: 'done' },
  { left: '40%', top: '52%', state: 'done' },
  { left: '58%', top: '62%', state: 'current' },
  { left: '76%', top: '40%', state: 'todo' },
] as const;

/**
 * Khung "Học sinh thấy" (Figma V6-02): ảnh bản đồ của thế giới đã chọn với vài điểm bài mẫu và dải tên khoá, để giáo viên hình dung
 * khoá hiện ra thế nào trong app. Chỉ minh hoạ: điểm bài không phải bài thật của khoá.
 */
export function StudentPreview({ world, title }: { world: WorldInfo; title: string }) {
  const t = useTranslations('centerAdmin.studio');
  const map = worldMapImg(world);
  return (
    <section aria-label={t('previewLabel')} className="relative min-h-[210px] overflow-hidden rounded-[var(--radius-card)] border border-border bg-raised">
      <img src={map.src} srcSet={map.srcSet} sizes="(min-width: 768px) 320px, 100vw" alt="" loading="lazy" className="absolute inset-0 size-full object-cover" />
      <span className="absolute top-3 left-3 rounded-md bg-[rgba(11,22,52,0.7)] px-2.5 py-1.5 text-xs font-semibold text-white">{t('previewTag')}</span>
      {NODES.map((node, index) => (
        <span
          key={index}
          aria-hidden="true"
          style={{ left: node.left, top: node.top }}
          className={`num absolute grid size-[34px] -translate-x-1/2 -translate-y-1/2 place-items-center rounded-full border-[3px] border-white text-sm font-extrabold ${
            node.state === 'done'
              ? 'bg-[#ffc531] text-[#5a3b00] shadow-[0_4px_0_#b77d00]'
              : node.state === 'current'
                ? 'bg-site-orange text-white shadow-[0_4px_0_var(--site-orange-edge)]'
                : 'bg-white text-ink shadow-[0_4px_0_#9fb0d0]'
          }`}
        >
          {node.state === 'current' ? <span className="size-2.5 rounded-full bg-white" /> : index + 1}
        </span>
      ))}
      <span className="absolute inset-x-3 bottom-3 truncate rounded-md bg-site-orange px-3 py-1.5 text-center text-xs font-bold tracking-wide text-white uppercase shadow-[0_3px_0_var(--site-orange-edge)]">
        {title}
      </span>
    </section>
  );
}
