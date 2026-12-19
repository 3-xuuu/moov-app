'use client';

import { CenterAvatar } from '@/shared/ui/CenterAvatar';

/**
 * Logo ở góc trái thanh trên chỉ để nhận diện trung tâm. Học sinh đổi trung tâm trong menu Em, mục "Trung tâm của em".
 */
export function CenterBrand({ name, logoUrl }: { name: string; logoUrl: string | null }) {
  return (
    <div role="img" aria-label={name} className="shrink-0">
      <span className="lg:hidden">
        <CenterAvatar name={name} logoUrl={logoUrl} size={52} />
      </span>
      <span className="hidden lg:block">
        <CenterAvatar name={name} logoUrl={logoUrl} size={68} />
      </span>
    </div>
  );
}
