import { ShopFrame } from '@/features/center-admin/ui/shop/ShopTabs';
import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';
import { PromoScreen } from '@/features/promo/ui/PromoScreen';

export default function ShopPromoCodesPage() {
  return (
    <RequireOwner>
      <ShopFrame>
        <PromoScreen area="center" />
      </ShopFrame>
    </RequireOwner>
  );
}
