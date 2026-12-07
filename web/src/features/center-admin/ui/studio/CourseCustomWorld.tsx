'use client';

import Link from 'next/link';
import { useTranslations } from 'next-intl';
import { SECONDARY_BUTTON } from '@/shared/ui/Button';
import { useWorlds } from '../worlds/worldsApi';

/**
 * Thế giới riêng của khoá (W4): chọn "cảnh mẫu của Moov" hay một thế giới riêng của trung tâm ĐÃ XUẤT BẢN và dựa trên đúng mẫu đang chọn ở trên (api kiểm lại: `COURSE_WORLD_MISMATCH`). Chọn là lưu ngay,
 * như ô chọn thế giới mẫu; học sinh thấy sau khi xuất bản lại khoá (gắn thế giới là thay đổi của khoá), còn sửa nội dung thế giới thì chỉ cần xuất bản thế giới.
 */
export function CourseCustomWorld({
  baseWorld,
  customWorldId,
  busy,
  onChange,
}: {
  baseWorld: string | undefined;
  customWorldId: string | undefined;
  busy: boolean;
  onChange: (id: string | null) => void;
}) {
  const t = useTranslations('centerAdmin.studio');
  const worlds = useWorlds();
  // Thế giới đang gắn luôn có mặt trong danh sách (kể cả khi đã đổi mẫu hay lưu trữ), để ô chọn không hiện sai giá trị.
  const options = (worlds.data ?? []).filter((world) => world.id === customWorldId || (world.publishedVersion > 0 && world.baseWorld === baseWorld));
  const empty = worlds.isSuccess && options.length === 0;

  return (
    <div className="min-w-0 rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <h2 id="course-custom-world-title" className="text-base font-semibold">
        {t('customWorldTitle')}
      </h2>
      <p id="course-custom-world-hint" className="mt-0.5 text-[13px] text-muted">
        {t('customWorldHint')}
      </p>
      <div className="mt-3 flex flex-wrap items-center gap-3">
        <select
          aria-labelledby="course-custom-world-title"
          aria-describedby="course-custom-world-hint"
          value={customWorldId ?? ''}
          disabled={busy || worlds.isPending || !baseWorld}
          onChange={(event) => onChange(event.target.value || null)}
          className="h-11 min-w-[220px] rounded-[var(--radius-control)] border border-control bg-surface px-3 text-sm disabled:opacity-60"
        >
          <option value="">{t('customWorldNone')}</option>
          {options.map((world) => (
            <option key={world.id} value={world.id}>
              {world.name}
            </option>
          ))}
        </select>
        <Link href="/admin/worlds" className={`inline-flex h-10 items-center rounded-[var(--radius-control)] px-4 text-sm font-medium focus-visible:outline-2 focus-visible:outline-accent ${SECONDARY_BUTTON}`}>
          {t('customWorldManage')}
        </Link>
      </div>
      {empty ? <p className="mt-2 text-xs text-muted">{t('customWorldEmpty')}</p> : null}
    </div>
  );
}
