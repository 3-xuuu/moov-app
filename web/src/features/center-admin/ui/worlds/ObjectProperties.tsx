'use client';

import { useTranslations } from 'next-intl';
import { MAX_OBJECT_WIDTH, MIN_OBJECT_WIDTH, MOTIONS, WORLD_COLLECTIBLES, type WorldObject, type WorldScene } from '@/shared/worldScene';
import { Button } from '@/shared/ui/Button';
import type { ObjectPatch } from './sceneEdit';

/** Món sưu tầm đang dùng ở đồ vật khác của thế giới (mỗi món chỉ giấu một lần, mỗi phòng một món). */
function usedElsewhere(scene: WorldScene, roomIndex: number, objectIndex: number): { items: ReadonlySet<string>; roomHasOne: boolean } {
  const items = new Set<string>();
  let roomHasOne = false;
  scene.rooms.forEach((room, r) =>
    room.objects.forEach((object, o) => {
      if (!object.collectible || (r === roomIndex && o === objectIndex)) return;
      items.add(object.collectible);
      if (r === roomIndex) roomHasOne = true;
    }),
  );
  return { items, roomHasOne };
}

/**
 * Thuộc tính của đồ vật đang chọn: cỡ, chuyển động, món sưu tầm giấu trong đó (lấy từ danh mục của thế giới gốc), đổi ảnh, nhân đôi, xoá. Toạ độ chỉnh bằng kéo hay phím mũi tên trên canvas.
 */
export function ObjectProperties({
  object,
  scene,
  roomIndex,
  objectIndex,
  baseWorld,
  canDuplicate,
  onChange,
  onChangeArt,
  onDuplicate,
  onRemove,
}: {
  object: WorldObject;
  scene: WorldScene;
  roomIndex: number;
  objectIndex: number;
  baseWorld: string;
  canDuplicate: boolean;
  onChange: (patch: ObjectPatch) => void;
  onChangeArt: () => void;
  onDuplicate: () => void;
  onRemove: () => void;
}) {
  const t = useTranslations('centerAdmin.worlds.object');
  const tItems = useTranslations('student.collectibles.items');
  const catalog = WORLD_COLLECTIBLES[baseWorld] ?? [];
  const { items, roomHasOne } = usedElsewhere(scene, roomIndex, objectIndex);

  return (
    <section aria-label={t('title', { n: objectIndex + 1 })} className="flex flex-col gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-4">
      <h3 className="text-sm font-semibold">{t('title', { n: objectIndex + 1 })}</h3>

      <label className="flex flex-col gap-1 text-[13px] font-medium">
        <span>
          {t('width')} <span className="num font-normal text-muted">{object.w}px</span>
        </span>
        <input type="range" min={MIN_OBJECT_WIDTH} max={MAX_OBJECT_WIDTH} step={2} value={object.w} onChange={(event) => onChange({ w: Number(event.target.value) })} className="h-11 w-full accent-[var(--accent)]" />
      </label>

      <label className="flex flex-col gap-1 text-[13px] font-medium">
        {t('motion')}
        <select value={object.motion} onChange={(event) => onChange({ motion: event.target.value as WorldObject['motion'] })} className="h-11 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-sm font-normal">
          {MOTIONS.map((motion) => (
            <option key={motion} value={motion}>
              {t(`motions.${motion}`)}
            </option>
          ))}
        </select>
      </label>

      <label className="flex flex-col gap-1 text-[13px] font-medium">
        {t('collectible')}
        <select
          value={object.collectible ?? ''}
          onChange={(event) => onChange({ collectible: event.target.value || null })}
          // Phòng đã có một món giấu ở đồ vật khác thì không chọn thêm được (trừ khi đồ vật này đang giữ món của chính nó).
          disabled={roomHasOne && !object.collectible}
          className="h-11 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-sm font-normal disabled:opacity-60"
        >
          <option value="">{t('collectibleNone')}</option>
          {catalog.map((item) => (
            <option key={item} value={item} disabled={items.has(item)}>
              {tItems(item)}
              {items.has(item) ? ` · ${t('collectibleUsed')}` : ''}
            </option>
          ))}
        </select>
        <span className="text-xs font-normal text-muted">{t(roomHasOne && !object.collectible ? 'collectibleRoomFull' : 'collectibleHint')}</span>
      </label>

      <div className="flex flex-wrap gap-2">
        <Button onClick={onChangeArt}>{t('changeArt')}</Button>
        <Button onClick={onDuplicate} disabled={!canDuplicate}>
          {t('duplicate')}
        </Button>
        <Button variant="danger" onClick={onRemove}>
          {t('remove')}
        </Button>
      </div>
    </section>
  );
}
