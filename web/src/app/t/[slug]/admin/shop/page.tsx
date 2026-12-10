import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';
import { OrdersScreen } from '@/features/center-admin/ui/shop/OrdersScreen';

/** Cửa hàng khoá, đơn mua của phụ huynh (Figma V6-06). Chỉ chủ trung tâm. */
export default function ShopOrdersPage() {
  return (
    <RequireOwner>
      <OrdersScreen />
    </RequireOwner>
  );
}
