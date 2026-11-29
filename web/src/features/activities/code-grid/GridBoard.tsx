'use client';

import { useId } from 'react';

const CELL = 48;
const ROTATION = [0, 90, 180, 270];

export type BoardState = { x: number; y: number; dir: number; taken: ReadonlySet<string> };

/**
 * Lưới của bài lập trình Robot (U15, A11): SVG tự vẽ (không ảnh) cho nét gọn ở mọi cỡ màn. Ký tự ô theo `GridRunner` (api). Robot Moov xoay theo hướng
 * và trượt giữa các ô (CSS transition, tắt khi người dùng chọn giảm chuyển động). `state` null là lưới trống (trình soạn). Xu đã nhặt (khoá `x,y`) không vẽ.
 * Chỉ là hình: trình đọc màn hình nhận một câu mô tả (`label`) thay cho từng ô.
 *
 * @param failure ô robot đứng lúc gặp lỗi: viền đỏ nhấp nháy quanh ô đó
 */
export function GridBoard({ rows, state, failure, label, onCell }: {
  rows: readonly string[];
  state: BoardState | null;
  failure?: { x: number; y: number } | null;
  label: string;
  /** Trình soạn: bấm vào một ô. */
  onCell?: (x: number, y: number) => void;
}) {
  const id = useId();
  const height = rows.length;
  const width = rows[0]?.length ?? 0;
  return (
    <svg viewBox={`0 0 ${width * CELL} ${height * CELL}`} role="img" aria-label={label} className="block h-auto w-full max-w-[560px] rounded-[var(--radius-card)] bg-[#4ade80] shadow-sm select-none">
      <defs>
        <pattern id={`${id}-wave`} width="16" height="12" patternUnits="userSpaceOnUse">
          <path d="M0 6 Q4 2 8 6 T16 6" fill="none" stroke="#bae6fd" strokeWidth="2" strokeLinecap="round" />
        </pattern>
      </defs>
      {rows.map((row, y) =>
        [...row].map((char, x) => {
          const key = `${x},${y}`;
          const start = '^>v<'.includes(char);
          const base = char === '=' ? '#cbd5e1' : char === '~' ? '#38bdf8' : (x + y) % 2 === 0 ? '#86efac' : '#6ee7a1';
          return (
            <g key={key} transform={`translate(${x * CELL} ${y * CELL})`} onClick={onCell ? () => onCell(x, y) : undefined} className={onCell ? 'cursor-pointer' : undefined}>
              <rect width={CELL} height={CELL} fill={base} stroke="#00000014" />
              {char === '~' ? <rect width={CELL} height={CELL} fill={`url(#${id}-wave)`} /> : null}
              {char === '=' ? (
                <>
                  <circle cx="8" cy="8" r="2" fill="#94a3b8" />
                  <circle cx={CELL - 8} cy="8" r="2" fill="#94a3b8" />
                  <circle cx="8" cy={CELL - 8} r="2" fill="#94a3b8" />
                  <circle cx={CELL - 8} cy={CELL - 8} r="2" fill="#94a3b8" />
                </>
              ) : null}
              {char === 'B' ? (
                <g>
                  <rect x="7" y="7" width="34" height="34" rx="4" fill="#b45309" stroke="#78350f" strokeWidth="2" />
                  <path d="M10 10 38 38M38 10 10 38" stroke="#78350f" strokeWidth="2" />
                </g>
              ) : null}
              {char === 'T' ? (
                <g>
                  <rect x="21" y="26" width="6" height="14" rx="2" fill="#78350f" />
                  <circle cx="24" cy="21" r="13" fill="#15803d" />
                  <circle cx="18" cy="24" r="7" fill="#16a34a" />
                </g>
              ) : null}
              {char === 'o' && !state?.taken.has(key) ? (
                <g>
                  <circle cx="24" cy="24" r="10" fill="#facc15" stroke="#a16207" strokeWidth="2" />
                  <circle cx="21" cy="21" r="3" fill="#fef9c3" />
                </g>
              ) : null}
              {char === '*' ? (
                <g>
                  <rect x="12" y="8" width="3" height="32" fill="#475569" />
                  <path d="M15 9h20l-5 7 5 7H15z" fill="#ef4444" />
                </g>
              ) : null}
              {start && !state ? <Robot dir={'^>v<'.indexOf(char)} /> : null}
            </g>
          );
        }),
      )}
      {failure ? <rect x={failure.x * CELL + 2} y={failure.y * CELL + 2} width={CELL - 4} height={CELL - 4} rx="6" fill="none" stroke="#dc2626" strokeWidth="4" className="motion-safe:animate-pulse" /> : null}
      {state ? (
        <g
          style={{ transform: `translate(${state.x * CELL}px, ${state.y * CELL}px)`, transition: 'transform 300ms ease' }}
          className="motion-reduce:!transition-none"
        >
          <Robot dir={state.dir} />
        </g>
      ) : null}
    </svg>
  );
}

/** Robot Moov nhìn từ trên xuống: thân navy, kính cyan, mũi tên trắng chỉ hướng đi. Xoay quanh tâm ô, có chuyển động mượt. */
function Robot({ dir }: { dir: number }) {
  return (
    <g style={{ transform: `rotate(${ROTATION[dir % 4]}deg)`, transformOrigin: `${CELL / 2}px ${CELL / 2}px`, transition: 'transform 200ms ease' }} className="motion-reduce:!transition-none">
      <rect x="9" y="9" width="30" height="30" rx="9" fill="#0b1d4d" stroke="#ffffff" strokeWidth="2" />
      <rect x="15" y="14" width="18" height="9" rx="4.5" fill="#22d3ee" />
      <path d="M24 3 31 12H17z" fill="#ffffff" />
    </g>
  );
}
