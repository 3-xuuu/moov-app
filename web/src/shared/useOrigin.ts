import { useSyncExternalStore } from 'react';

const noSubscribe = () => () => {};

/**
 * Origin của trang, null khi render ở server. Dùng `useSyncExternalStore` thay vì đọc `window` lúc render: server và lần
 * hydrate đầu cùng ra null, rồi React render lại với giá trị thật, không lệch hydration.
 */
export function useOrigin(): string | null {
  return useSyncExternalStore(noSubscribe, () => window.location.origin, () => null);
}
