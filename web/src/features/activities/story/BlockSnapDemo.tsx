'use client';

import { useEffect, useState } from 'react';
import { GROUP_COLOR, type BlockGroup } from './guide';
import { useCalm } from './useCalm';

/** Một khối của ví dụ: tên đã dịch và nhóm (để tô màu). */
export type SnapBlock = { key: string; label: string; group: BlockGroup };

/**
 * Ví dụ "khối ghép lần lượt" của Bí kíp (không cần ảnh động của giáo viên): các khối rơi xuống và dính vào nhau từng cái một (CSS transition), dừng lại một nhịp rồi làm lại từ đầu.
 * Giảm chuyển động thì hiện sẵn cả chồng, đứng yên. Chồng khối luôn có đủ chữ trong DOM (cái chưa tới chỉ trong suốt) nên bố cục không nhảy và trình đọc màn hình đọc đủ, là một danh sách.
 * Chỉ để minh hoạ thứ tự: tên khối là chữ (màu chỉ là viền), nên không ai phải phân biệt bằng màu.
 */
export function BlockSnapDemo({ blocks, label }: { blocks: SnapBlock[]; label: string }) {
  const calm = useCalm();
  // Số khối đang hiện; vượt `blocks.length` là nhịp nghỉ trước khi làm lại.
  const [shown, setShown] = useState(0);
  useEffect(() => {
    if (calm || blocks.length === 0) return;
    const timer = window.setTimeout(() => setShown((n) => (n >= blocks.length + 2 ? 0 : n + 1)), shown >= blocks.length ? 900 : 650);
    return () => window.clearTimeout(timer);
  }, [calm, shown, blocks.length]);

  if (blocks.length === 0) return null;
  return (
    <ol aria-label={label} className="mx-auto flex w-full max-w-72 flex-col">
      {blocks.map((block, index) => {
        const on = calm || index < shown;
        const color = GROUP_COLOR[block.group];
        return (
          <li
            key={block.key}
            style={{ borderLeftColor: color, backgroundColor: `color-mix(in srgb, ${color} 14%, white)` }}
            className={`relative -mt-px min-h-12 rounded-md border-2 border-l-[10px] border-site-line px-3 py-2.5 font-display text-base font-bold text-site-ink first:mt-0 motion-safe:transition-[opacity,transform] motion-safe:duration-300 ${
              on ? 'translate-y-0 opacity-100' : '-translate-y-3 opacity-0'
            }`}
          >
            {/* Nấc nhô ở đáy: dáng khối ghép vào khối dưới (trang trí). */}
            {index < blocks.length - 1 ? <span aria-hidden="true" className="absolute -bottom-[7px] left-5 h-2 w-6 rounded-b-md border-x-2 border-b-2 border-site-line" style={{ backgroundColor: `color-mix(in srgb, ${color} 14%, white)` }} /> : null}
            {block.label}
          </li>
        );
      })}
    </ol>
  );
}
