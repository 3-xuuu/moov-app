import { CodeBatchScreen } from '@/features/center-admin/ui/CodeBatchScreen';

type Props = { params: Promise<{ batchId: string }> };

/** <slug>.app.moovpark.com/admin/codes/<lô>: mã trong một lô, tải Excel và PDF thẻ in. */
export default async function CodeBatchPage({ params }: Props) {
  const { batchId } = await params;
  return <CodeBatchScreen batchId={batchId} />;
}
