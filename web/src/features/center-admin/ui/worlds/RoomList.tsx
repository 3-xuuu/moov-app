'use client';

import { useTranslations } from 'next-intl';
import type { WorldRoom } from '@/shared/worldScene';
import { SortableItem, SortableList } from '../studio/SortableList';
import { Button } from '@/shared/ui/Button';

/**
 * Danh sách phòng của thế giới (cột trái, trên điện thoại là hàng ngang dưới thanh trên): chọn phòng, kéo đổi thứ tự (dùng lại `SortableList`: tay cầm, bàn phím), thêm và xoá phòng.
 * Thứ tự phòng là thứ tự đường đi của học sinh: phòng đầu là chặng đầu.
 */
export function RoomList({
  rooms,
  current,
  canAdd,
  onSelect,
  onReorder,
  onAdd,
  onRemove,
}: {
  rooms: readonly WorldRoom[];
  current: number;
  canAdd: boolean;
  onSelect: (index: number) => void;
  onReorder: (ids: string[]) => void;
  onAdd: () => void;
  onRemove: (index: number) => void;
}) {
  const t = useTranslations('centerAdmin.worlds.editor');
  return (
    <nav aria-label={t('rooms')} className="flex min-w-0 flex-col gap-2">
      <SortableList ids={rooms.map((room) => room.id)} onReorder={onReorder}>
        <ol className="flex flex-col gap-1.5">
          {rooms.map((room, index) => {
            const name = room.name || t('roomDefault', { n: index + 1 });
            const selected = index === current;
            return (
              <SortableItem key={room.id} id={room.id} title={name}>
                {(handle) => (
                  <div className={`flex items-center gap-0.5 rounded-[var(--radius-control)] border pr-1 ${selected ? 'border-accent bg-accent-soft' : 'border-border bg-surface'}`}>
                    {handle}
                    <button
                      type="button"
                      aria-current={selected ? 'true' : undefined}
                      onClick={() => onSelect(index)}
                      className="min-h-11 min-w-0 flex-1 truncate rounded-[var(--radius-control)] px-1 text-left text-sm font-medium focus-visible:outline-2 focus-visible:outline-accent"
                    >
                      <span className="num mr-1.5 text-muted">{index + 1}.</span>
                      {name}
                    </button>
                    {rooms.length > 1 ? (
                      <button
                        type="button"
                        aria-label={t('removeRoom', { name })}
                        onClick={() => onRemove(index)}
                        className="inline-flex size-9 flex-none items-center justify-center rounded-[var(--radius-control)] text-muted hover:bg-raised hover:text-negative focus-visible:outline-2 focus-visible:outline-accent"
                      >
                        <span aria-hidden="true">×</span>
                      </button>
                    ) : null}
                  </div>
                )}
              </SortableItem>
            );
          })}
        </ol>
      </SortableList>
      <Button onClick={onAdd} disabled={!canAdd}>
        {t('addRoom')}
      </Button>
      {!canAdd ? <p className="text-xs text-muted">{t('roomLimit')}</p> : null}
    </nav>
  );
}
