'use client';

import { RouteErrorScreen } from '@/shared/ui/RouteErrorScreen';

export default function AdminError({ error, reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return <RouteErrorScreen skin="admin" home="/admin" frame="block" error={error} reset={reset} />;
}
