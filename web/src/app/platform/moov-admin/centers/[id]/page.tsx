import { CenterDetailScreen } from '@/features/moov-admin/ui/CenterDetailScreen';

type Props = { params: Promise<{ id: string }> };

export default async function MoovAdminCenterPage({ params }: Props) {
  const { id } = await params;
  return <CenterDetailScreen centerId={id} />;
}
