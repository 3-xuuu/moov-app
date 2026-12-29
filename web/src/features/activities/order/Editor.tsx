'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { ChoiceMedia, BlocksEditor, ExplanationField, ItemCard, RowControls, TextInput, moved } from '../editor/fields';
import { newId, newKey, type EditorProps } from '../editor/model';

const MAX_ITEMS = 10;

/** ORDER: các mục theo thứ tự ĐÚNG. Học sinh nhận bản đã xáo, nên giáo viên soạn đúng thứ tự rồi thôi. */
export function OrderEditor({ content, onChange }: EditorProps<'ORDER'>) {
  const t = useTranslations('centerAdmin.activityEditor');
  const { items } = content;

  return (
    <div className="flex flex-col gap-4">
      <BlocksEditor label={t('promptOptional')} blocks={content.prompt} onChange={(prompt) => onChange({ ...content, prompt })} />
      <p className="text-sm text-muted">{t('orderHint')}</p>
      <ul className="flex flex-col gap-2">
        {items.map((item, index) => (
          <ItemCard
            key={item._k}
            title={t('orderItem', { n: index + 1 })}
            controls={<RowControls index={index} length={items.length} minLength={2} label={t('orderItem', { n: index + 1 })} onMove={(from, to) => onChange({ ...content, items: moved(items, from, to) })} onRemove={() => onChange({ ...content, items: items.filter((entry) => entry._k !== item._k) })} />}
          >
            <TextInput label={t('orderText')} value={item.text} maxLength={300} onChange={(text) => onChange({ ...content, items: items.map((entry) => (entry._k === item._k ? { ...entry, text } : entry)) })} />
            <ChoiceMedia
              image={item.imageMediaId}
              audio={item.audioMediaId}
              onImage={(imageMediaId) => onChange({ ...content, items: items.map((entry) => (entry._k === item._k ? { ...entry, imageMediaId } : entry)) })}
              onAudio={(audioMediaId) => onChange({ ...content, items: items.map((entry) => (entry._k === item._k ? { ...entry, audioMediaId } : entry)) })}
            />
          </ItemCard>
        ))}
      </ul>
      <div>
        <Button disabled={items.length >= MAX_ITEMS} onClick={() => onChange({ ...content, items: [...items, { _k: newKey(), id: newId(), text: '' }] })}>
          {t('addOrderItem')}
        </Button>
      </div>
      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}
