'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh (mẫu Moov trong public/site, ảnh trung tâm ở bucket công khai), không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useRef, type KeyboardEvent, type PointerEvent } from 'react';
import { RoomCanvas, RoomObjects, RoomTrail, mirrorX } from '@/features/student/ui/map/rooms/RoomCanvas';
import type { RoomSpec } from '@/features/student/ui/map/rooms/scenes';
import type { Selection } from './sceneEdit';

const NODE = 64;

/**
 * Khung một phòng trong trình soạn (W4): vẽ bằng chính `RoomCanvas` của học sinh (bản xem trước đúng như em thấy), cộng các tay nắm để dời chỗ đặt bài, rương và đồ vật. Kéo bằng Pointer Events
 * (`setPointerCapture`: chuột, bút và chạm dùng chung một đường; `touch-action: none` chỉ trên các tay nắm, nên vùng còn lại vẫn cuộn trang trên điện thoại); phím mũi tên dịch 1 điểm (Shift: 10).
 * Tọa độ là điểm ảnh của khung thiết kế 360×540, nên độ dời của con trỏ chia cho `scale`. Chế độ xem trước bỏ hết tay nắm và vẽ đồ vật chuyển động như bản đồ học sinh.
 */
export function RoomCanvasEditor({
  spec,
  scale,
  selection,
  preview,
  onSelect,
  onMove,
  onNudge,
}: {
  spec: RoomSpec;
  scale: number;
  selection: Selection | null;
  preview: boolean;
  onSelect: (selection: Selection | null) => void;
  /** Dời phần tử tới toạ độ tuyệt đối trong khung (kéo). */
  onMove: (selection: Selection, x: number, y: number) => void;
  /** Dịch phần tử một khoảng (phím mũi tên). */
  onNudge: (selection: Selection, dx: number, dy: number) => void;
}) {
  const t = useTranslations('centerAdmin.worlds.editor');
  const route = [...spec.slots, spec.chest];
  const mx = mirrorX(false);
  const is = (kind: Selection['kind'], index: number) => selection?.kind === kind && selection.index === index;

  return (
    // Bấm vào chỗ trống của phòng thì bỏ chọn; các tay nắm chặn nổi bọt để không bỏ chọn chính nó.
    <div onPointerDown={() => onSelect(null)} className="select-none">
      <RoomCanvas spec={spec} scale={scale}>
        <RoomTrail route={route} walked={spec.slots.map(() => false)} flowTo={-1} />
        {preview ? (
          <RoomObjects spec={spec} mx={mx} />
        ) : (
          spec.objects.map((object, index) => (
            <Handle
              key={object.id}
              label={t('objectLabel', { n: index + 1 })}
              selected={is('object', index)}
              scale={scale}
              origin={[object.x, object.y]}
              style={{ left: object.x, top: object.y, width: object.w }}
              className="rounded-md"
              onSelect={() => onSelect({ kind: 'object', index })}
              onMove={(x, y) => onMove({ kind: 'object', index }, x, y)}
              onNudge={(dx, dy) => onNudge({ kind: 'object', index }, dx, dy)}
            >
              <img src={object.src} alt="" width={object.w} height={object.w} draggable={false} className="pointer-events-none h-auto w-full object-contain" />
            </Handle>
          ))
        )}
        {spec.slots.map((slot, index) => (
          <Handle
            key={`slot-${index}`}
            label={t('slotLabel', { n: index + 1 })}
            selected={is('slot', index)}
            scale={scale}
            origin={slot}
            style={{ left: slot[0] - NODE / 2, top: slot[1] - NODE / 2, width: NODE, height: NODE, zIndex: 2 }}
            className="rounded-full"
            onSelect={() => onSelect({ kind: 'slot', index })}
            onMove={(x, y) => onMove({ kind: 'slot', index }, x, y)}
            onNudge={(dx, dy) => onNudge({ kind: 'slot', index }, dx, dy)}
            disabled={preview}
          >
            <span className={`grid size-full place-items-center rounded-full bg-white font-display text-xl font-bold text-site-text-2 shadow-[0_5px_0_var(--site-lift,#c7d3ea)] ${index === 0 ? 'bg-site-orange text-site-night' : ''}`}>
              <span className="num">{index + 1}</span>
            </span>
          </Handle>
        ))}
        <Handle
          label={t('chestLabel')}
          selected={is('chest', 0)}
          scale={scale}
          origin={spec.chest}
          style={{ left: spec.chest[0] - NODE / 2, top: spec.chest[1] - NODE / 2, width: NODE, height: NODE, zIndex: 2 }}
          className="rounded-full"
          onSelect={() => onSelect({ kind: 'chest', index: 0 })}
          onMove={(x, y) => onMove({ kind: 'chest', index: 0 }, x, y)}
          onNudge={(dx, dy) => onNudge({ kind: 'chest', index: 0 }, dx, dy)}
          disabled={preview}
        >
          <span className="grid size-full place-items-center rounded-full bg-white shadow-[0_5px_0_var(--site-lift,#c7d3ea)]">
            <img src="/site/chest.webp" alt="" width={44} height={44} draggable={false} className="size-11 object-contain" />
          </span>
        </Handle>
      </RoomCanvas>
    </div>
  );
}

function Handle({
  label,
  selected,
  scale,
  origin,
  disabled = false,
  style,
  className = '',
  onSelect,
  onMove,
  onNudge,
  children,
}: {
  label: string;
  selected: boolean;
  scale: number;
  /** Toạ độ của phần tử lúc bắt đầu kéo (tâm với chỗ đặt bài và rương, góc trên trái với đồ vật): đúng cái `onMove` nhận lại. */
  origin: readonly [number, number];
  disabled?: boolean;
  style: React.CSSProperties;
  className?: string;
  onSelect: () => void;
  onMove: (x: number, y: number) => void;
  onNudge: (dx: number, dy: number) => void;
  children: React.ReactNode;
}) {
  const drag = useRef<{ pointer: number; startX: number; startY: number; originX: number; originY: number } | null>(null);

  function down(event: PointerEvent<HTMLButtonElement>) {
    event.stopPropagation();
    onSelect();
    drag.current = { pointer: event.pointerId, startX: event.clientX, startY: event.clientY, originX: origin[0], originY: origin[1] };
    event.currentTarget.setPointerCapture(event.pointerId);
  }

  function move(event: PointerEvent<HTMLButtonElement>) {
    const state = drag.current;
    if (!state || state.pointer !== event.pointerId) return;
    onMove(state.originX + (event.clientX - state.startX) / scale, state.originY + (event.clientY - state.startY) / scale);
  }

  function up(event: PointerEvent<HTMLButtonElement>) {
    if (drag.current?.pointer === event.pointerId) drag.current = null;
  }

  function key(event: KeyboardEvent<HTMLButtonElement>) {
    const step = event.shiftKey ? 10 : 1;
    const delta: Record<string, [number, number]> = { ArrowLeft: [-step, 0], ArrowRight: [step, 0], ArrowUp: [0, -step], ArrowDown: [0, step] };
    const move = delta[event.key];
    if (!move) return;
    event.preventDefault();
    onNudge(move[0], move[1]);
  }

  return (
    <button
      type="button"
      aria-label={label}
      aria-pressed={selected}
      disabled={disabled}
      onPointerDown={down}
      onPointerMove={move}
      onPointerUp={up}
      onPointerCancel={up}
      onKeyDown={key}
      onClick={(event) => {
        // Bàn phím (Enter, Space) chọn phần tử; chuột và chạm đã chọn ở pointerdown.
        event.stopPropagation();
        onSelect();
      }}
      style={{ ...style, touchAction: 'none' }}
      className={`absolute cursor-grab touch-none active:cursor-grabbing focus-visible:outline-4 focus-visible:outline-offset-2 focus-visible:outline-site-navy ${selected ? 'outline-4 outline-offset-2 outline-site-navy' : 'hover:outline-2 hover:outline-offset-2 hover:outline-site-navy/50'} ${className}`}
    >
      {children}
    </button>
  );
}

