'use client';

import { usePathname } from 'next/navigation';
import { RouteErrorScreen } from '@/shared/ui/RouteErrorScreen';

/**
 * Lỗi của chính layout `(student)`, `admin`, `buy` (ví dụ api không trả lời khi hỏi trung tâm): `error.tsx` cùng cấp không bắt được lỗi của layout cùng
 * cấp, thiếu file này thì rơi xuống `global-error.tsx`.
 */
export default function CenterError({ error, reset }: { error: Error & { digest?: string }; reset: () => void }) {
  const admin = usePathname().startsWith('/admin');
  return <RouteErrorScreen skin={admin ? 'admin' : 'kid'} home={admin ? '/admin' : '/'} error={error} reset={reset} />;
}
