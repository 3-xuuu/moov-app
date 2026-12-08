'use client';

import { useTranslations } from 'next-intl';
import { AppViewer } from './AppViewer';
import type { ShowcaseKind } from './kinds';
import { StageViewer } from './StageViewer';

/**
 * Phát một mục của phòng trưng bày theo loại. `base` là đường dẫn api của mục (học sinh: `/api/student/showcase/items/<id>`; giáo viên: `/api/admin/showcase/<id>`),
 * trả `/run` cho APP và `/file` cho STAGE. Sân khấu Bé (JR) chưa có trình chạy trên web (J2), nên hiện lời nhắn thân thiện.
 */
export function ShowcasePreview({ kind, base, storage }: { kind: ShowcaseKind; base: string; storage: string }) {
  const t = useTranslations('showcase.jr');
  if (kind === 'APP') return <AppViewer runUrl={`${base}/run`} storage={storage} />;
  if (kind === 'STAGE') return <StageViewer fileUrl={`${base}/file`} />;
  return (
    <div role="status" className="mx-auto flex max-w-md flex-col items-center gap-2 rounded-[var(--radius-card)] border border-control bg-surface p-6 text-center">
      <p className="font-display text-lg font-bold">{t('title')}</p>
      <p className="text-muted">{t('body')}</p>
    </div>
  );
}
