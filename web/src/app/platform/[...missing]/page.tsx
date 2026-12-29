import { notFound } from 'next/navigation';

/**
 * Bắt mọi địa chỉ không khớp route nào của khu này, để hiện `not-found.tsx` của khu (không có trang này thì Next chỉ dùng `app/not-found.tsx`). Phải
 * nằm ngoài mọi `loading.tsx`: có `loading.tsx` thì Next stream trước và trả 200.
 */
export default function Missing() {
  notFound();
}
