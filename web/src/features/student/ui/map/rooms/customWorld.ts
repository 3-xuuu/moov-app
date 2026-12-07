import { useQuery } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import { skyCss, type Motion, type RoomSpec, type Scene } from './scenes';

/**
 * Cảnh của thế giới riêng (W2): `GET /api/student/worlds/{id}` trả cảnh đã đổi ảnh ra đường dẫn (cùng hình với {@link RoomSpec}, riêng nền là 3 màu). Schema OpenAPI chỉ biết `scene` là JSON tự do
 * nên kiểu ở đây viết tay; {@link toScene} dựng lại từng trường chứ không tin cả khối (api đã kiểm chặt, nhưng một bản cũ hay lỗi mạng không được làm sập bản đồ).
 */
type ViewObject = { id: string; src: string; x: number; y: number; w: number; motion: Motion; collectible?: string };
type ViewRoom = { id: string; name?: string; art?: { src: string; srcSm: string }; sky: string[]; objects: ViewObject[]; slots: number[][]; chest: number[] };
export type CustomWorldView = { id: string; version: number; name: string; baseWorld: string; scene: { rooms: ViewRoom[] } };

const MOTIONS: readonly string[] = ['float', 'sway', 'blink', 'hop', 'none'];
const isPoint = (value: unknown): value is [number, number] => Array.isArray(value) && value.length >= 2 && Number.isFinite(value[0]) && Number.isFinite(value[1]);

export function toScene(view: CustomWorldView): Scene | null {
  const rooms: RoomSpec[] = [];
  for (const room of view.scene?.rooms ?? []) {
    const slots = (room.slots ?? []).filter(isPoint).map(([x, y]) => [x, y] as const);
    if (slots.length === 0 || !isPoint(room.chest) || !Array.isArray(room.sky) || room.sky.length < 3) continue;
    rooms.push({
      id: room.id,
      ...(room.name ? { name: room.name } : {}),
      sky: skyCss(room.sky),
      ...(room.art ? { art: room.art } : {}),
      stickers: true,
      objects: (room.objects ?? []).map((object) => ({ ...object, motion: (MOTIONS.includes(object.motion) ? object.motion : 'none') as Motion })),
      slots,
      chest: [room.chest[0], room.chest[1]],
    });
  }
  return rooms.length > 0 ? { rooms } : null;
}

/**
 * Cảnh thế giới riêng của khoá. `customWorld` null (khoá không gắn, hay thế giới chưa xuất bản hay đã lưu trữ) thì không tải gì và bản đồ dùng cảnh mẫu. Khoá query có `version`: thế giới được
 * xuất bản lại thì khoá mới tải bản mới (api trả ETag, nên tải lại khi chưa đổi chỉ là 304). Lỗi (404 do thế giới vừa bị ẩn, mất mạng) thì `scene` null và bản đồ rơi về cảnh mẫu.
 */
export function useCustomWorld(customWorld: { id?: string; version?: number } | undefined): { scene: Scene | null; pending: boolean } {
  const id = customWorld?.id;
  const query = useQuery({
    queryKey: ['student', 'world', id, customWorld?.version],
    queryFn: () => api.get<CustomWorldView>(`/api/student/worlds/${id}`),
    enabled: !!id,
    staleTime: Infinity,
    retry: 1,
  });
  return { scene: query.data ? toScene(query.data) : null, pending: !!id && query.isPending };
}
