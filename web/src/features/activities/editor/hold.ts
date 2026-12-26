import { createContext, useContext, useEffect } from 'react';

/**
 * Bài MỚI được tạo ở lần tự lưu đầu rồi màn chuyển sang sửa nó, tức là dựng lại cả form. Phần đang giữ thứ sẽ mất theo (bản thu giọng
 * chưa bấm dùng) thì gọi `useHold(true)` để màn hoãn chuyển; hàm trả về của `hold` nhả ra.
 */
export const HoldContext = createContext<() => () => void>(() => () => {});

export function useHold(active: boolean) {
  const hold = useContext(HoldContext);
  useEffect(() => (active ? hold() : undefined), [active, hold]);
}
