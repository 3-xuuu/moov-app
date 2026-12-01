import { TemplateEditorScreen } from '@/features/moov-admin/ui/templates/TemplateEditorScreen';

export default async function MoovAdminTemplatePage({ params }: { params: Promise<{ templateId: string }> }) {
  const { templateId } = await params;
  return <TemplateEditorScreen templateId={templateId} />;
}
