import { ShopFrame } from '@/features/center-admin/ui/shop/ShopTabs';
import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';
import { InvoiceScreen } from '@/features/invoice/ui/InvoiceScreen';

export default function ShopInvoicesPage() {
  return (
    <RequireOwner>
      <ShopFrame>
        <InvoiceScreen area="center" />
      </ShopFrame>
    </RequireOwner>
  );
}
