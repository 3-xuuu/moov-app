'use client';

import { centerUrl, platformUrl } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import type { StudentCenter } from './queries';

/** Tên hiển thị của một trung tâm trong menu: tên app đã chốt, rồi tên trung tâm, rồi slug. */
export function centerName(center: Pick<StudentCenter, 'appName' | 'name' | 'slug'>): string {
  return center.appName ?? center.name ?? center.slug ?? '';
}

/**
 * Trang chủ app của một trung tâm khác, dựng từ origin đang mở (giữ giao thức và cổng ở dev). Mỗi trung tâm là một origin
 * riêng nên đổi trung tâm là mở trang của nó. null khi chưa biết origin (lúc render ở server) hoặc thiếu slug.
 */
export function useCenterHome(slug: string | undefined): string | null {
  const origin = useOrigin();
  if (!origin || !slug) return null;
  return centerUrl(platformUrl(origin, ''), slug, '/');
}
