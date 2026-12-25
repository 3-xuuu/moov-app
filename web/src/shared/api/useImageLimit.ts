'use client';

import { useQuery } from '@tanstack/react-query';
import { useFormatter } from 'next-intl';
import { formatBytes } from '../formatBytes';
import { api } from './http';
import type { components } from './schema';

type Limits = components['schemas']['ImageLimitsView'];
export type ImageLimitKind = keyof Limits;

const MB = 1024 ** 2;
/** Mặc định của api (V165), chỉ để câu gợi ý có số trong lúc chờ hay khi không đọc được giới hạn thật. */
const DEFAULTS: Record<ImageLimitKind, number> = { logo: 2 * MB, cover: 4 * MB, landing: 4 * MB, certificate: 2 * MB, world: 2 * MB, worldRoom: 4 * MB, worldSticker: 2 * MB, worldTile: 5 * MB };

/**
 * Giới hạn dung lượng của một loại ảnh (Moov admin đổi được). `size` để ghi vào câu gợi ý. `tooLarge` để báo sớm, khỏi tải lên rồi mới bị
 * từ chối; chưa biết giới hạn thật thì luôn false và để api quyết định.
 */
export function useImageLimit(kind: ImageLimitKind): { size: string; tooLarge: (file: File) => boolean } {
  const format = useFormatter();
  const limits = useQuery({ queryKey: ['admin', 'image-limits'], queryFn: () => api.get<Limits>('/api/admin/image-limits'), staleTime: 5 * 60_000 });
  const max = limits.data?.[kind];
  return { size: formatBytes(format, max ?? DEFAULTS[kind]), tooLarge: (file) => max !== undefined && file.size > max };
}
