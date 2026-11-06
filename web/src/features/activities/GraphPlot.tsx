'use client';

import functionPlot from 'function-plot';
import { useEffect, useRef } from 'react';
import { useTranslations } from 'next-intl';

type Props = { expressions: string[]; xMin: number; xMax: number; yMin: number; yMax: number };

/**
 * Đồ thị hàm số. Biểu thức do giáo viên nhập đi vào bộ tính của function-plot, nên api chỉ nhận ký tự toán học, hàm trong danh
 * sách cho phép và khoảng hữu hạn (`ActivityCodec`); ở đây vẫn bọc try/catch để biểu thức lạ không làm vỡ cả bài. Nạp bằng
 * `next/dynamic` (AGENTS.md, mục Bundle). Tắt zoom và kéo: đồ thị là hình minh hoạ, không làm vướng cuộn trang trên điện thoại.
 */
export default function GraphPlot({ expressions, xMin, xMax, yMin, yMax }: Props) {
  const t = useTranslations('student.learn');
  const target = useRef<HTMLDivElement>(null);
  const failedText = t('graphFailed');
  // Khoá theo nội dung: mảng mới mỗi lần render không được vẽ lại đồ thị.
  const key = expressions.join('|');

  useEffect(() => {
    const element = target.current;
    if (!element) return;
    const width = Math.min(element.clientWidth || 320, 640);
    try {
      functionPlot({
        target: element,
        width,
        height: Math.round(width * 0.7),
        grid: true,
        disableZoom: true,
        xAxis: { domain: [xMin, xMax] },
        yAxis: { domain: [yMin, yMax] },
        data: key.split('|').map((fn) => ({ fn, graphType: 'polyline' as const })),
      });
    } catch {
      // Ghi thẳng vào phần tử đồ thị (nó do thư viện quản lý, React không vẽ gì trong đó): tránh setState trong effect.
      element.textContent = failedText;
      element.classList.add('p-2', 'text-sm', 'text-negative');
    }
    return () => element.replaceChildren();
  }, [key, xMin, xMax, yMin, yMax, failedText]);

  return (
    <div ref={target} role="img" aria-label={t('graph', { expressions: expressions.join(', ') })} className="w-full touch-pan-y overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface" />
  );
}
