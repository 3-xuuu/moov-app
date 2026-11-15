import { SendCodesScreen } from '@/features/center-admin/ui/codes/SendCodesScreen';

type Props = { params: Promise<{ batchId: string }> };

/** <slug>.app.moovpark.com/admin/codes/<lô>/send: gửi mã của lô cho phụ huynh qua email (A3, Figma V5-08). */
export default async function SendCodesPage({ params }: Props) {
  const { batchId } = await params;
  return <SendCodesScreen batchId={batchId} />;
}
