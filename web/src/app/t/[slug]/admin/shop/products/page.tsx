import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';
import { ProductsScreen } from '@/features/center-admin/ui/shop/ProductsScreen';

/** Cửa hàng khoá, sản phẩm (Figma V6-05). Chỉ chủ trung tâm. */
export default function ShopProductsPage() {
  return (
    <RequireOwner>
      <ProductsScreen />
    </RequireOwner>
  );
}
