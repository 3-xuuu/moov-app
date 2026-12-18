import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';
import { LandingEditorScreen } from '@/features/center-admin/ui/shop/LandingEditorScreen';

export default async function ShopLandingEditorPage({ params }: { params: Promise<{ courseId: string }> }) {
  const { courseId } = await params;
  return (
    <RequireOwner>
      <LandingEditorScreen courseId={courseId} />
    </RequireOwner>
  );
}
