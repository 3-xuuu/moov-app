'use client';

import { useState } from 'react';

export type Column = { key: string; label: string; value: number; text: string };

/**
 * Biểu đồ cột một chuỗi (một loại tiền, một trục). Cả chiều cao cột là vùng rê chuột; số của cột đang rê hiện ở dòng trên biểu đồ.
 * Bảng số bên dưới màn là bản đọc được cho bàn phím và trình đọc màn hình.
 */
export function RevenueChart({ label, columns, max }: { label: string; columns: Column[]; max: string }) {
  const [active, setActive] = useState<number>();
  const top = Math.max(...columns.map((c) => c.value), 1);
  const current = active === undefined ? undefined : columns[active];
  const ticks = [...new Set([0, Math.floor((columns.length - 1) / 2), columns.length - 1])];
  return (
    <figure className="min-w-0">
      <figcaption className="flex flex-wrap items-baseline justify-between gap-2 text-sm">
        <span className="font-medium">{label}</span>
        <span className="num text-muted">{current ? `${current.label}: ${current.text}` : max}</span>
      </figcaption>
      <div className="mt-2 overflow-x-auto">
        <div role="img" aria-label={label} style={{ minWidth: columns.length * 4 }}>
          <div className="flex h-40 items-stretch gap-px border-b border-control border-t border-t-border sm:gap-0.5" onPointerLeave={(e) => { if (e.pointerType !== 'touch') setActive(undefined); }}>
            {columns.map((column, i) => (
              <div key={column.key} className="flex min-w-0 flex-1 items-end justify-center" onPointerEnter={() => setActive(i)} onPointerDown={() => setActive(i)}>
                <div
                  className={`w-full max-w-6 rounded-t ${active === i ? 'bg-accent-ink' : 'bg-accent'}`}
                  // Có doanh thu thì luôn thấy được cột, dù rất nhỏ so với đỉnh.
                  style={{ height: column.value ? `max(2px, ${(column.value / top) * 100}%)` : 0 }}
                />
              </div>
            ))}
          </div>
          <div className="num mt-1 flex justify-between gap-2 text-xs text-muted">
            {ticks.map((i) => <span key={columns[i]!.key}>{columns[i]!.label}</span>)}
          </div>
        </div>
      </div>
    </figure>
  );
}
