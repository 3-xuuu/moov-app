import { BRAND_FONTS } from '@/shared/fonts';
import { PageNotFound } from '@/shared/ui/PageNotFound';

export default function NotFound() {
  return (
    <div className={BRAND_FONTS}>
      <PageNotFound skin="site" home="/" />
    </div>
  );
}
