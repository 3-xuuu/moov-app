'use client';

import { RouteErrorScreen } from '@/shared/ui/RouteErrorScreen';

export type RouteErrorProps = { error: Error & { digest?: string }; reset: () => void };

/**
 * Màn lỗi chung của các nhóm route học sinh (`error.tsx` của `(student)`, `(hub)`, `(focus)`). Có lối về trang chủ, vì lỗi ở layout làm mất cả thanh
 * điều hướng. `frame="block"` khi còn nằm trong khung của `(hub)`.
 */
export function RouteError({ error, reset, frame }: RouteErrorProps & { frame?: 'page' | 'block' }) {
  return <RouteErrorScreen skin="kid" home="/" frame={frame} error={error} reset={reset} />;
}
