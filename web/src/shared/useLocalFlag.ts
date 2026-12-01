'use client';

import { useCallback, useSyncExternalStore } from 'react';

/** Đọc và ghi localStorage có thể ném lỗi (cửa sổ riêng tư, chặn dữ liệu trang): coi như không có và render vẫn đúng. */
function read(key: string): boolean {
  try {
    return window.localStorage.getItem(key) === '1';
  } catch {
    return false;
  }
}

/**
 * Cờ bật/tắt nhớ trong trình duyệt này (tiện cho từng người xem, không phải trạng thái thật: không về server, không sang máy khác). Server render và lần hydrate đầu là `false`,
 * rồi React render lại với giá trị đã lưu. Đổi ở tab này hay tab khác đều cập nhật.
 */
export function useLocalFlag(key: string): [boolean, (value: boolean) => void] {
  const subscribe = useCallback(
    (notify: () => void) => {
      const onStorage = (event: StorageEvent) => {
        if (event.key === key || event.key === null) notify();
      };
      window.addEventListener('storage', onStorage);
      window.addEventListener(`local-flag:${key}`, notify);
      return () => {
        window.removeEventListener('storage', onStorage);
        window.removeEventListener(`local-flag:${key}`, notify);
      };
    },
    [key],
  );
  const value = useSyncExternalStore(subscribe, () => read(key), () => false);
  const set = useCallback(
    (next: boolean) => {
      try {
        if (next) window.localStorage.setItem(key, '1');
        else window.localStorage.removeItem(key);
      } catch {
        // Không ghi được: cờ chỉ không nhớ, màn vẫn dùng được.
      }
      // `storage` chỉ bắn ở tab khác: tab này tự thông báo.
      window.dispatchEvent(new Event(`local-flag:${key}`));
    },
    [key],
  );
  return [value, set];
}
