import { WorldEditorScreen } from '@/features/center-admin/ui/worlds/WorldEditorScreen';

/** <slug>.app.moovpark.com/admin/worlds/<id>: trình soạn một thế giới riêng. */
export default async function WorldEditorPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  return <WorldEditorScreen id={id} />;
}
