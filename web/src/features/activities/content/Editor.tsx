'use client';

import { useTranslations } from 'next-intl';
import { BlocksEditor } from '../editor/fields';
import type { EditorProps } from '../editor/model';

/** CONTENT: trang lý thuyết, chỉ gồm các khối nội dung. */
export function ContentEditor({ content, onChange }: EditorProps<'CONTENT'>) {
  const t = useTranslations('centerAdmin.activityEditor');
  return <BlocksEditor label={t('contentBlocks')} blocks={content.blocks} onChange={(blocks) => onChange({ ...content, blocks })} />;
}
