import { ADMIN_FONTS } from '@/shared/fontInter';
import { PageNotFound } from '@/shared/ui/PageNotFound';

export default function NotFound() {
  return (
    <div className={ADMIN_FONTS}>
      <PageNotFound skin="admin" home="/moov-admin" />
    </div>
  );
}
