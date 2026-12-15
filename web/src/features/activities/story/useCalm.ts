'use client';

import { useSyncExternalStore } from 'react';

const QUERY = '(prefers-reduced-motion: reduce)';

const subscribe = (listener: () => void) => {
  const media = window.matchMedia(QUERY);
  media.addEventListener('change', listener);
  return () => media.removeEventListener('change', listener);
};

/** Em chọn giảm chuyển động (`prefers-reduced-motion`): chữ hiện đủ ngay, không nảy, không trượt. Ở server coi là có chuyển động (không có gì chạy lúc đó). */
export function useCalm(): boolean {
  return useSyncExternalStore(subscribe, () => window.matchMedia(QUERY).matches, () => false);
}
