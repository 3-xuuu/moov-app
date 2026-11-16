'use client';

import functionPlot from 'function-plot';
import { useEffect, useRef } from 'react';
import { useTranslations } from 'next-intl';
import { compileExpression, sampleSegments } from './mathExpression';

type Props = { expressions: string[]; xMin: number; xMax: number; yMin: number; yMax: number };

// Màu mỗi biểu thức (d3 category10, như mặc định của function-plot). Đặt tường minh vì mỗi đoạn liền nét là một mục dữ liệu riêng.
const COLORS = ['#1f77b4', '#ff7f0e', '#2ca02c', '#d62728', '#9467bd', '#8c564b'];

/**
 * Đồ thị hàm số. Biểu thức do giáo viên nhập được TÍNH Ở ĐÂY (`mathExpression.ts`, không `eval`) rồi đưa cho function-plot dạng
 * điểm: bộ tính của chính function-plot dùng `new Function`, bị CSP của prod chặn (không có `unsafe-eval`). Api chỉ nhận ký tự
 * toán học, hàm trong danh sách cho phép và khoảng hữu hạn (`ActivityCodec`); ở đây vẫn bọc try/catch để biểu thức lạ không làm
 * vỡ cả bài. Nạp bằng `next/dynamic` (AGENTS.md, mục Bundle). Tắt zoom và kéo: đồ thị là hình minh hoạ, không làm vướng cuộn trang trên điện thoại.
 * Vẽ lại khi chiều rộng khung đổi (xoay màn hình, đổi cỡ cửa sổ): SVG có chiều rộng cố định, không co theo khung.
 */
export default function GraphPlot({ expressions, xMin, xMax, yMin, yMax }: Props) {
  const t = useTranslations('student.learn');
  const target = useRef<HTMLDivElement>(null);
  const failedText = t('graphFailed');
  // Khoá theo nội dung: mảng mới mỗi lần render không được vẽ lại đồ thị. Biểu thức không chứa "|" (ActivityCodec) nên an toàn làm dấu tách.
  const key = expressions.join('|');

  useEffect(() => {
    const element = target.current;
    if (!element) return;
    let drawnWidth = 0;

    const draw = () => {
      element.replaceChildren();
      element.classList.remove('p-2', 'text-sm', 'text-negative');
      const width = Math.min(element.clientWidth || 320, 640);
      drawnWidth = width;
      try {
        const data = key.split('|').flatMap((expression, index) =>
          sampleSegments(compileExpression(expression), xMin, xMax, yMin, yMax, Math.max(200, width)).map((points) => ({
            fnType: 'points' as const,
            graphType: 'polyline' as const,
            points,
            color: COLORS[index % COLORS.length],
          })),
        );
        functionPlot({
          target: element,
          width,
          height: Math.round(width * 0.7),
          grid: true,
          disableZoom: true,
          xAxis: { domain: [xMin, xMax] },
          yAxis: { domain: [yMin, yMax] },
          data,
        });
      } catch {
        // Ghi thẳng vào phần tử đồ thị (nó do thư viện quản lý, React không vẽ gì trong đó): tránh setState trong effect.
        element.textContent = failedText;
        element.classList.add('p-2', 'text-sm', 'text-negative');
      }
    };

    draw();
    // Chỉ vẽ lại khi chiều rộng đổi đáng kể: vẽ xong, SVG không làm khung đổi cỡ nên không lặp vô hạn.
    const observer = new ResizeObserver(() => {
      if (Math.abs(Math.min(element.clientWidth, 640) - drawnWidth) > 8) draw();
    });
    observer.observe(element);
    return () => {
      observer.disconnect();
      element.replaceChildren();
    };
  }, [key, xMin, xMax, yMin, yMax, failedText]);

  return (
    <div ref={target} role="img" aria-label={t('graph', { expressions: expressions.join(', ') })} className="w-full touch-pan-y overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface" />
  );
}
