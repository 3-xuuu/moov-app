'use client';

import { useEffect, useState, type CSSProperties } from 'react';

/**
 * Chiều cao thanh trên dính của một màn, đặt vào `--lesson-header` để phần dính bên dưới (thanh nghe, tab đoạn văn) nằm ngay dưới thanh đó, không chui xuống sau nó.
 * Trả hàm ref (không phải đối tượng ref): thanh trên có khi chỉ hiện sau vài lượt vẽ.
 */
export function useHeaderHeight(initial = 72): [(node: HTMLElement | null) => void, CSSProperties] {
  const [node, setNode] = useState<HTMLElement | null>(null);
  const [height, setHeight] = useState(initial);
  useEffect(() => {
    if (!node) return;
    const observer = new ResizeObserver(() => setHeight(node.offsetHeight));
    observer.observe(node);
    return () => observer.disconnect();
  }, [node]);
  return [setNode, { '--lesson-header': `${height}px` } as CSSProperties];
}
