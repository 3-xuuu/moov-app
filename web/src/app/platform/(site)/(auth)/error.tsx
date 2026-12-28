'use client';

import { RouteErrorScreen } from '@/shared/ui/RouteErrorScreen';

export default function AuthError({ error, reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return <RouteErrorScreen skin="site" home="/" error={error} reset={reset} />;
}
