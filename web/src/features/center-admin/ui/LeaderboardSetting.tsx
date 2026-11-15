'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Setting = components['schemas']['LeaderboardSetting'];

const KEY = ['admin', 'leaderboard'] as const;

/**
 * Bật tắt bảng xếp hạng tuần của app học sinh (api B5, `PUT /api/admin/leaderboard`, chỉ OWNER). Tắt thì mục "Xếp hạng"
 * biến khỏi app học sinh; XP và huy hiệu vẫn tính. Không có frame Figma riêng: đặt ở Thương hiệu app cùng các cài đặt app.
 */
export function LeaderboardSetting() {
  const t = useTranslations('centerAdmin.branding.leaderboard');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const setting = useQuery({ queryKey: KEY, queryFn: () => api.get<Setting>('/api/admin/leaderboard') });
  const save = useMutation({
    mutationFn: (enabled: boolean) => api.put<Setting>('/api/admin/leaderboard', { enabled }),
    onSuccess: (saved) => queryClient.setQueryData(KEY, saved),
  });

  if (setting.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (setting.isError) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{errorText(setting.error)}</Notice>
        <Button onClick={() => setting.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }
  // Đang lưu thì hiện giá trị vừa chọn (lạc quan); lỗi thì quay về giá trị đã lưu và báo lỗi.
  const enabled = save.isPending ? save.variables : setting.data.enabled === true;

  return (
    <div className="flex flex-col gap-3">
      <label className="flex cursor-pointer items-start gap-3">
        <input
          type="checkbox"
          role="switch"
          checked={enabled}
          disabled={save.isPending}
          onChange={(event) => save.mutate(event.target.checked)}
          className="mt-0.5 size-5 shrink-0 accent-[var(--primary)]"
        />
        <span>
          <span className="block text-sm font-medium">{t('label')}</span>
          <span className="mt-0.5 block text-[13px] text-muted">{enabled ? t('on') : t('off')}</span>
        </span>
      </label>
      {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
    </div>
  );
}
