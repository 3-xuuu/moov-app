import { CenterNotFound } from '@/shared/ui/CenterNotFound';

/**
 * Nơi bắt `notFound()` của các layout `(student)`, `buy`, `[...missing]`, `privacy-policy`: chúng chỉ gọi khi không có trung tâm. Trang không tồn tại
 * của một trung tâm CÓ THẬT thì có `not-found.tsx` riêng ở segment sâu hơn.
 */
export default function NotFound() {
  return <CenterNotFound />;
}
