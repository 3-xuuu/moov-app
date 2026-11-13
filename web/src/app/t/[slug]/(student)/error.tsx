'use client';

import { RouteError } from '@/features/student/ui/RouteError';

export default function StudentRouteError({ reset }: { error: Error; reset: () => void }) {
  return <RouteError reset={reset} />;
}
