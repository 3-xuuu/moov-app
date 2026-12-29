'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { ChoiceMedia, BlocksEditor, ExplanationField, ItemCard, MediaPicker, RowControls, TextInput, moved } from '../editor/fields';
import { newId, newKey, type EditorProps } from '../editor/model';

const MAX_PAIRS = 10;

/** MATCH: các cặp trái-phải. Học sinh thấy cột phải đã xáo; vế phải không được trùng nhau (api kiểm tra). */
export function MatchEditor({ content, onChange }: EditorProps<'MATCH'>) {
  const t = useTranslations('centerAdmin.activityEditor');
  const { pairs } = content;
  const patch = (key: string, change: Partial<(typeof pairs)[number]>) => onChange({ ...content, pairs: pairs.map((pair) => (pair._k === key ? { ...pair, ...change } : pair)) });

  return (
    <div className="flex flex-col gap-4">
      <BlocksEditor label={t('promptOptional')} blocks={content.prompt} onChange={(prompt) => onChange({ ...content, prompt })} />
      <ul className="flex flex-col gap-2">
        {pairs.map((pair, index) => (
          <ItemCard
            key={pair._k}
            title={t('pair', { n: index + 1 })}
            controls={<RowControls index={index} length={pairs.length} minLength={2} label={t('pair', { n: index + 1 })} onMove={(from, to) => onChange({ ...content, pairs: moved(pairs, from, to) })} onRemove={() => onChange({ ...content, pairs: pairs.filter((entry) => entry._k !== pair._k) })} />}
          >
            <TextInput label={t('pairLeft')} value={pair.left} maxLength={300} onChange={(left) => patch(pair._k, { left })} />
            <MediaPicker kind="IMAGE" label={t('pairLeftImage')} value={pair.leftImageMediaId} onChange={(leftImageMediaId) => patch(pair._k, { leftImageMediaId })} />
            <ChoiceMedia of={t('pairLeft')} audio={pair.leftAudioMediaId} onAudio={(leftAudioMediaId) => patch(pair._k, { leftAudioMediaId })} />
            <TextInput label={t('pairRight')} value={pair.right} maxLength={300} onChange={(right) => patch(pair._k, { right })} />
            <ChoiceMedia of={t('pairRight')} image={pair.rightImageMediaId} audio={pair.rightAudioMediaId} onImage={(rightImageMediaId) => patch(pair._k, { rightImageMediaId })} onAudio={(rightAudioMediaId) => patch(pair._k, { rightAudioMediaId })} />
          </ItemCard>
        ))}
      </ul>
      <div>
        <Button disabled={pairs.length >= MAX_PAIRS} onClick={() => onChange({ ...content, pairs: [...pairs, { _k: newKey(), id: newId(), left: '', right: '', leftImageMediaId: '' }] })}>
          {t('addPair')}
        </Button>
      </div>
      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}
