'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { ItemCard, MediaPicker, RowControls, TextInput, moved } from '../editor/fields';
import { newCard, type EditorProps } from '../editor/model';

const MAX_CARDS = 60;

/** FLASHCARD: các thẻ lật được. Mặt trước và mặt sau là chữ; phiên âm, ví dụ, ảnh và audio là tuỳ chọn. Mỗi từ một thẻ (sổ tay từ vựng gộp theo từ). */
export function FlashcardEditor({ content, onChange }: EditorProps<'FLASHCARD'>) {
  const t = useTranslations('centerAdmin.activityEditor');
  const { cards } = content;
  const patch = (key: string, change: Partial<(typeof cards)[number]>) => onChange({ ...content, cards: cards.map((card) => (card._k === key ? { ...card, ...change } : card)) });

  return (
    <div className="flex flex-col gap-3">
      <ul className="flex flex-col gap-2">
        {cards.map((card, index) => (
          <ItemCard
            key={card._k}
            title={t('card', { n: index + 1 })}
            controls={<RowControls index={index} length={cards.length} label={t('card', { n: index + 1 })} onMove={(from, to) => onChange({ ...content, cards: moved(cards, from, to) })} onRemove={() => onChange({ ...content, cards: cards.filter((entry) => entry._k !== card._k) })} />}
          >
            <TextInput label={t('cardFront')} value={card.front} maxLength={300} onChange={(front) => patch(card._k, { front })} />
            <TextInput label={t('cardBack')} value={card.back} maxLength={300} onChange={(back) => patch(card._k, { back })} />
            <TextInput label={t('cardPhonetic')} value={card.phonetic} maxLength={100} onChange={(phonetic) => patch(card._k, { phonetic })} />
            <TextInput label={t('cardExample')} value={card.example} maxLength={500} onChange={(example) => patch(card._k, { example })} />
            <MediaPicker kind="IMAGE" label={t('cardImage')} value={card.imageMediaId} onChange={(imageMediaId) => patch(card._k, { imageMediaId })} />
            <MediaPicker kind="AUDIO" label={t('cardAudio')} value={card.audioMediaId} onChange={(audioMediaId) => patch(card._k, { audioMediaId })} />
            <MediaPicker kind="VIDEO" label={t('cardVideo')} value={card.videoMediaId ?? ''} onChange={(videoMediaId) => patch(card._k, { videoMediaId })} />
          </ItemCard>
        ))}
      </ul>
      <div>
        <Button disabled={cards.length >= MAX_CARDS} onClick={() => onChange({ ...content, cards: [...cards, newCard()] })}>
          {t('addCard')}
        </Button>
      </div>
    </div>
  );
}
