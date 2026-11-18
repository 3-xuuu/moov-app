import { PrintCardsScreen } from '@/features/center-admin/ui/codes/PrintCardsScreen';

type Props = { params: Promise<{ batchId: string }> };

/** <slug>.app.moovpark.com/admin/codes/<lô>/print: xem trước thẻ in A4 và chọn tuỳ chọn trước khi tải PDF (Figma V5-09). */
export default async function PrintCardsPage({ params }: Props) {
  const { batchId } = await params;
  return <PrintCardsScreen batchId={batchId} />;
}
