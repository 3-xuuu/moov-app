import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { api, ApiError } from '@/shared/api/http';
import type { WorldScene } from '@/shared/worldScene';

/**
 * Thế giới riêng của trung tâm (Nhóm 9, W4): kiểu và truy vấn của màn quản trị. Schema OpenAPI chỉ biết `scene` là JSON tự do và mọi trường là tuỳ chọn (springdoc), nên kiểu viết tay theo
 * `WorldAdminService` của api; cảnh được kiểm lại bằng `checkScene` (bản sao luật của api) trước khi gửi.
 */
export type WorldTemplate = { slug: string; nameVi: string; nameEn: string; rooms: number; /** Có mẫu bản đồ đường mòn (Nhóm 13). */ trail: boolean; /** Có mẫu đi ngang. */ trailH?: boolean };

export type WorldSummary = {
  id: string;
  name: string;
  baseWorld: string;
  draftVersion: number;
  publishedVersion: number;
  publishedAt: string | null;
  updatedAt: string;
  unpublishedChanges: boolean;
  courses: number;
  rooms: number;
  /** `rooms` hay `trail`, và số chấm bài của đường mòn. */
  kind: 'rooms' | 'trail';
  pins: number;
};

export type WorldDetail = {
  id: string;
  name: string;
  baseWorld: string;
  draftVersion: number;
  publishedVersion: number;
  publishedAt: string | null;
  unpublishedChanges: boolean;
  courses: number;
  /** Số phòng tối đa (setting `world.max_rooms`, không quá `MAX_ROOMS`): trình soạn kiểm theo số này chứ không theo trần cứng. */
  maxRooms: number;
  /** Cảnh nháp ở dạng tham chiếu (cái gửi lại khi lưu). */
  scene: WorldScene;
};

export type WorldAssetKind = 'ROOM' | 'STICKER' | 'TILE';
export type WorldAsset = { id: string; kind: WorldAssetKind; url: string; urlSm: string | null; createdAt: string; ratioW?: number | null; ratioH?: number | null; seamScore?: number | null };

export const worldsKey = ['admin', 'worlds'] as const;
export const worldKey = (id: string) => ['admin', 'worlds', id] as const;
export const assetsKey = ['admin', 'world-assets'] as const;

export function useWorlds() {
  return useQuery({ queryKey: worldsKey, queryFn: () => api.get<WorldSummary[]>('/api/admin/worlds'), staleTime: 0 });
}

export function useWorldTemplates() {
  return useQuery({ queryKey: ['admin', 'world-templates'], queryFn: () => api.get<WorldTemplate[]>('/api/admin/worlds/templates'), staleTime: 5 * 60_000 });
}

export function useWorldAssets() {
  return useQuery({ queryKey: assetsKey, queryFn: () => api.get<WorldAsset[]>('/api/admin/worlds/assets'), staleTime: 60_000 });
}

/** Mã lỗi mà api kèm câu tiếng Việt cụ thể (chỗ nào của cảnh sai, ảnh sai ở đâu): hiện nguyên câu đó thay vì câu chung. */
const SERVER_MESSAGE = new Set(['WORLD_SCENE_INVALID', 'INVALID_IMAGE', 'IMAGE_TOO_LARGE']);

/** Câu báo lỗi cho người dùng: câu của api với lỗi nội dung cảnh và ảnh, còn lại theo `centerAdmin.worlds.errors.<CODE>`, lạ thì câu chung. */
export function useWorldError() {
  const t = useTranslations('centerAdmin.worlds.errors');
  const tErrors = useTranslations('errors');
  return (error: unknown): string => {
    if (error instanceof ApiError) {
      if (SERVER_MESSAGE.has(error.code) && error.message) return error.message;
      if (t.has(error.code)) return t(error.code);
      if (tErrors.has(error.code)) return tErrors(error.code);
    }
    return tErrors('generic');
  };
}
