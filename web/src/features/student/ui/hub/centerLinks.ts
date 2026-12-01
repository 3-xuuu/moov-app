'use client';

import { centerUrl, platformUrl } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import type { StudentCenter } from './queries';

/** Tên hiển thị của một trung tâm trong menu: tên app đã chốt, rồi tên trung tâm, rồi slug. */
export function centerName(center: Pick<StudentCenter, 'appName' | 'name' | 'slug'>): string {
  return center.appName ?? center.name ?? center.slug ?? '';
}

/**
 * Trang chủ app của một trung tâm khác. Mỗi trung tâm là một origin riêng nên đổi trung tâm là mở trang của nó. Ưu tiên `origin` api trả (tên miền riêng đã xác minh nếu có, C5); không thì dựng
 * subdomain từ origin đang mở (giữ giao thức và cổng ở dev; chỉ đúng khi đang ở trang Moov hay một subdomain). null khi chưa biết origin (lúc render ở server) hoặc thiếu slug.
 */
export function useCenterHome(center: Pick<StudentCenter, 'slug' | 'origin'>): string | null {
  const origin = useOrigin();
  if (center.origin) return `${center.origin}/`;
  if (!origin || !center.slug) return null;
  return centerUrl(platformUrl(origin, ''), center.slug, '/');
}
