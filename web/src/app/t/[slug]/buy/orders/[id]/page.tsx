import { OrderScreen } from '@/features/buy/OrderScreen';

/** Trang đơn mua: mã QR chuyển khoản, chờ thanh toán, hoặc mã kích hoạt khi đã trả. Token xem đơn ở localStorage của trình duyệt đã đặt đơn. */
export default async function OrderPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  return <OrderScreen orderId={id} />;
}
