'use client';

import { RouteError, type RouteErrorProps } from '@/features/student/ui/RouteError';

export default function StudentRouteError(props: RouteErrorProps) {
  return <RouteError {...props} frame="block" />;
}
