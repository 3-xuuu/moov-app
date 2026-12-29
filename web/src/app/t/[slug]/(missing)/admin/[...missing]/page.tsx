import { notFound } from 'next/navigation';

/**
 * Bắt mọi địa chỉ không có thật của khu quản trị. Nằm trong route group `(missing)` để KHÔNG ở dưới `loading.tsx` của khu (Next sẽ stream trước và
 * trả 200), nên cũng không qua khung và cổng đăng nhập của khu: chỉ cần nói "không có trang này".
 */
export default function Missing() {
  notFound();
}
