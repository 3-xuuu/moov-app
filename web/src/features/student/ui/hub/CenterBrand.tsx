'use client';

import { useTranslations } from 'next-intl';
import { CenterAvatar } from '@/shared/ui/CenterAvatar';
import { useStudentBrand } from '../brandContext';

/**
 * Logo và tên trung tâm ở góc trái thanh trên (Figma V1-01, C6): chỉ để nhận diện, KHÔNG có menu chuyển trung tâm (chuyển ở menu Em, mục "Trung tâm của em"). Dòng "Chạy trên Moov App" theo
 * công tắc của trung tâm (C4).
 */
export function CenterBrand({ name, logoUrl }: { name: string; logoUrl: string | null }) {
  const t = useTranslations('student.hub');
  const hideMoov = useStudentBrand().hideMoovBadge;
  return (
    <div className="flex min-w-0 shrink items-center gap-2.5">
      <CenterAvatar name={name} logoUrl={logoUrl} size={40} />
      <span className="flex min-w-0 flex-col text-left">
        <span className="truncate font-display text-[15px] font-bold text-site-ink lg:text-base">{name}</span>
        {hideMoov ? null : <span className="hidden truncate text-xs text-site-muted lg:block">{t('runsOnMoov')}</span>}
      </span>
    </div>
  );
}
