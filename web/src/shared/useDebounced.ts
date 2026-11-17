'use client';

import { useEffect, useState } from 'react';

/** Giá trị trễ `ms` mili giây sau lần đổi cuối: ô tìm gõ xong rồi mới hỏi api. */
export function useDebounced<T>(value: T, ms: number): T {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const timer = setTimeout(() => setDebounced(value), ms);
    return () => clearTimeout(timer);
  }, [value, ms]);
  return debounced;
}
