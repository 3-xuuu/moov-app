'use client';

import { CenterAvatar } from '@/shared/ui/CenterAvatar';

/**
 * Logo ở góc trái thanh trên chỉ để nhận diện trung tâm. Học sinh đổi trung tâm trong menu Em, mục "Trung tâm của em".
 */
export function CenterBrand({ name, logoUrl }: { name: string; logoUrl: string | null }) {
  return (
    <div role="img" aria-label={name} className="shrink-0">
      <CenterAvatar name={name} logoUrl={logoUrl} size={48} />
    </div>
  );
}
