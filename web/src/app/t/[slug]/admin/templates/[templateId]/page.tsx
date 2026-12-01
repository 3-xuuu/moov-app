import { TemplateScreen } from '@/features/center-admin/ui/templates/TemplateScreen';

export default async function TemplatePage({ params }: { params: Promise<{ templateId: string }> }) {
  const { templateId } = await params;
  return <TemplateScreen templateId={templateId} />;
}
