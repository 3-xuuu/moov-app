'use client';

import {
  DndContext,
  KeyboardSensor,
  PointerSensor,
  closestCenter,
  useSensor,
  useSensors,
  type DragEndEvent,
} from '@dnd-kit/core';
import { SortableContext, arrayMove, sortableKeyboardCoordinates, useSortable, verticalListSortingStrategy } from '@dnd-kit/sortable';
import { CSS } from '@dnd-kit/utilities';
import { useTranslations } from 'next-intl';
import type { ReactNode } from 'react';

type ListProps = {
  /** Id theo thứ tự đang hiện. */
  ids: string[];
  /** Gọi với danh sách id theo thứ tự mới, chỉ khi thứ tự thật sự đổi. */
  onReorder: (ids: string[]) => void;
  /**
   * Khoá kéo thả khi đang lưu: hai lệnh đổi thứ tự chồng nhau thì kết quả về sau có thể là của lệnh cũ, màn hình lệch với server.
   */
  disabled?: boolean;
  children: ReactNode;
};

/**
 * Danh sách kéo thả dọc. Có bàn phím (Space nhấc, mũi tên di chuyển) và chạm trên điện thoại, vì chỉ kéo được từ nút
 * tay cầm (`SortableItem`): vùng còn lại của dòng vẫn cuộn trang bình thường (AGENTS.md, mục PWA: luôn có cách thay thế).
 */
export function SortableList({ ids, onReorder, disabled = false, children }: ListProps) {
  const t = useTranslations('centerAdmin.studio');
  const sensors = useSensors(
    // Phải kéo quá 4px mới tính là kéo, để chạm vào tay cầm không vô tình đổi thứ tự.
    useSensor(PointerSensor, { activationConstraint: { distance: 4 } }),
    useSensor(KeyboardSensor, { coordinateGetter: sortableKeyboardCoordinates }),
  );

  function onDragEnd({ active, over }: DragEndEvent) {
    if (disabled || !over || active.id === over.id) return;
    const from = ids.indexOf(String(active.id));
    const to = ids.indexOf(String(over.id));
    if (from < 0 || to < 0) return;
    onReorder(arrayMove(ids, from, to));
  }

  return (
    <DndContext
      sensors={sensors}
      collisionDetection={closestCenter}
      onDragEnd={onDragEnd}
      accessibility={{ screenReaderInstructions: { draggable: t('dragInstructions') } }}
    >
      <SortableContext items={ids} strategy={verticalListSortingStrategy} disabled={disabled}>
        {children}
      </SortableContext>
    </DndContext>
  );
}

type ItemProps = {
  id: string;
  /** Tên mục, đọc ra ở nút tay cầm. */
  title: string;
  /** Nhận nút tay cầm để đặt vào chỗ thích hợp của dòng. */
  children: (handle: ReactNode) => ReactNode;
};

export function SortableItem({ id, title, children }: ItemProps) {
  const t = useTranslations('centerAdmin.studio');
  const { attributes, listeners, setNodeRef, setActivatorNodeRef, transform, transition, isDragging } = useSortable({ id });

  const handle = (
    <button
      type="button"
      ref={setActivatorNodeRef}
      aria-label={t('dragHandle', { title })}
      // touch-action: none chỉ trên tay cầm: kéo từ đây không cuộn trang, còn lại vẫn cuộn được.
      className="inline-flex h-11 w-9 flex-none cursor-grab touch-none items-center justify-center rounded-[var(--radius-control)] text-muted hover:bg-raised focus-visible:outline-2 focus-visible:outline-accent active:cursor-grabbing"
      {...attributes}
      {...listeners}
    >
      <svg width="16" height="16" viewBox="0 0 16 16" fill="currentColor" aria-hidden="true">
        <circle cx="5.5" cy="3.5" r="1.25" />
        <circle cx="10.5" cy="3.5" r="1.25" />
        <circle cx="5.5" cy="8" r="1.25" />
        <circle cx="10.5" cy="8" r="1.25" />
        <circle cx="5.5" cy="12.5" r="1.25" />
        <circle cx="10.5" cy="12.5" r="1.25" />
      </svg>
    </button>
  );

  return (
    <li
      ref={setNodeRef}
      style={{ transform: CSS.Translate.toString(transform), transition }}
      className={isDragging ? 'relative z-10 opacity-80 shadow-md' : undefined}
    >
      {children(handle)}
    </li>
  );
}
