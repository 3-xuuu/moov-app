'use client';

import { useSyncExternalStore } from 'react';

const noop = () => () => {};
// Làm tròn theo phút để mỗi lần đọc trong cùng phút ra cùng một số (useSyncExternalStore đòi snapshot ổn định).
const minuteNow = () => Math.floor(Date.now() / 60_000) * 60_000;

/**
 * Giờ hiện tại cho các số "còn N ngày" và nhãn hết hạn, null lúc render ở server và lần hydrate đầu: không đọc Date.now() khi
 * render (AGENTS.md, mục Hydration). Màn dùng nó phải có cách hiện hợp lý khi giờ còn null (không đoán "đã hết hạn" hay "còn hạn").
 */
export function useNow(): number | null {
  return useSyncExternalStore(noop, minuteNow, () => null);
}
