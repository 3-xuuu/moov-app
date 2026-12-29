'use client';

import { RouteErrorScreen } from '@/shared/ui/RouteErrorScreen';

export default function MoovAdminError({ error, reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return <RouteErrorScreen skin="admin" home="/moov-admin" frame="block" error={error} reset={reset} />;
}
