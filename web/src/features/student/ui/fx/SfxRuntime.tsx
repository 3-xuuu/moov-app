'use client';

import { useEffect } from 'react';
import { sfx } from './sfx';

const TAPPABLE = 'button, a[href], [role="radio"], [role="checkbox"], [role="switch"], input[type="checkbox"], input[type="radio"]';

/**
 * Tiếng chạm cho mọi nút, link, ô chọn trong app học sinh: một trình nghe chung ở gốc thay vì sửa từng nút. Nút bị khoá thì
 * không kêu. Gắn một lần ở layout học sinh, cạnh `PwaRuntime`.
 */
export function SfxRuntime() {
  useEffect(() => {
    const onPointer = (event: PointerEvent) => {
      if (!(event.target instanceof Element)) return;
      const target = event.target.closest(TAPPABLE);
      if (!target || target.closest('[aria-disabled="true"]') || (target instanceof HTMLButtonElement && target.disabled)) return;
      sfx.tap();
    };
    document.addEventListener('pointerdown', onPointer, { capture: true, passive: true });
    return () => document.removeEventListener('pointerdown', onPointer, { capture: true });
  }, []);
  return null;
}
