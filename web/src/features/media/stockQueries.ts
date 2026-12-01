import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

/** Kho ảnh chung của Moov và Pixabay (C3, api `MediaController`). Mọi ảnh nhập về là file RIÊNG của trung tâm. */
export type Media = components['schemas']['MediaView'];
export type SharedImage = components['schemas']['SharedView'];
export type StockHit = components['schemas']['StockHitView'];
type SharedPage = components['schemas']['PageResponseSharedView'];
type StockPage = components['schemas']['StockPage'];

/** Khoá gốc của thư viện media (`MediaScreen`, bộ chọn ảnh): nhập xong làm mới tất cả. */
export const MEDIA_KEY = ['admin', 'media'] as const;

export const SHARED_PAGE_SIZE = 24;

export function useSharedImages(q: string, page: number) {
  return useQuery({
    queryKey: [...MEDIA_KEY, 'shared', q, page],
    queryFn: () => api.get<SharedPage>('/api/admin/media/shared', { q: q || undefined, page, size: SHARED_PAGE_SIZE }),
    // URL ký của ảnh trong kho chung sống 1 giờ: chỉ dùng để xem trước.
    staleTime: 5 * 60_000,
  });
}

/** Chỉ hỏi khi có từ khoá (người dùng bấm Tìm): mỗi lần tìm tính vào hạn mức mỗi giờ của trung tâm. */
export function useStockImages(q: string, lang: string, page: number) {
  return useQuery({
    queryKey: [...MEDIA_KEY, 'stock', q, lang, page],
    queryFn: () => api.get<StockPage>('/api/admin/media/stock', { q, lang, page }),
    enabled: q !== '',
    // Kết quả tìm không đổi trong phiên (api cũng cache 24 giờ).
    staleTime: 60 * 60_000,
    retry: false,
  });
}

/** Nhập ảnh về thư viện của trung tâm (kho chung hoặc Pixabay). 201 là mới nhập, 200 là đã nhập từ trước: ảnh trả về dùng như nhau. */
export function useImportImage(source: 'shared' | 'stock') {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (id: string | number) => api.post<Media>(source === 'shared' ? `/api/admin/media/shared/${id}/import` : `/api/admin/media/stock/${id}/import`),
    onSuccess: (_media, id) => {
      // Làm mới danh sách của trung tâm, dung lượng, bộ chọn và dấu "đã nhập" ở kho chung; KHÔNG làm mới kết quả Pixabay (tìm lại tính vào hạn mức mỗi giờ).
      void queryClient.invalidateQueries({ queryKey: MEDIA_KEY, predicate: (query) => query.queryKey[2] !== 'stock' });
      // Kết quả Pixabay đã tải thì chỉ sửa tại chỗ dấu "đã nhập" của ảnh vừa nhập (không gọi lại api).
      if (source === 'stock') {
        queryClient.setQueriesData<StockPage>({ queryKey: [...MEDIA_KEY, 'stock'] }, (old) => (old ? { ...old, hits: (old.hits ?? []).map((hit) => (hit.id === id ? { ...hit, imported: true } : hit)) } : old));
      }
    },
  });
}
