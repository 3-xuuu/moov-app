'use client';

import { useTranslations } from 'next-intl';
import { COMPONENT_DEFS, SCREEN, childrenOf, type Component, type Design, type PropValue } from './model';

export type PropsOf = (component: Component) => Record<string, PropValue>;

/**
 * Một màn hình (`Screen1`...) trong khung điện thoại (Figma V2-16): vẽ cây thành phần của `design` (đã lọc theo màn). Ở Studio và màn thiết kế: bấm để chọn thành phần (`onSelect`). Khi chạy:
 * bấm nút gọi `onClick`, gõ vào ô nhập gọi `onType`. Thuộc tính lấy qua `propsOf` (lúc chạy là trạng thái hiện tại của bộ chạy, lúc thiết kế là giá trị đã đặt). Thành phần ẩn
 * (âm thanh, hẹn giờ, cảm biến lắc) hiện thành các thẻ nhỏ bên dưới màn hình. Ảnh chỉ lấy từ `assets` (media của bài), không bao giờ từ chữ em gõ.
 */
export function ScreenPreview({ design, screen = SCREEN, propsOf, assets, selected, onSelect, onClick, onType, onSlide, onToggle }: {
  /** Thiết kế ĐÃ lọc theo một màn hình (`screenDesign`); `screen` là tên màn đó, chỉ để đọc cho trình đọc màn hình. */
  design: Design;
  screen?: string;
  propsOf: PropsOf;
  assets: Record<string, string>;
  selected?: string | null;
  onSelect?: (id: string) => void;
  onClick?: (id: string) => void;
  onType?: (id: string, text: string) => void;
  onSlide?: (id: string, value: number) => void;
  onToggle?: (id: string, checked: boolean) => void;
}) {
  const t = useTranslations('student.learn.appBuilder');
  const hidden = design.components.filter((component) => COMPONENT_DEFS[component.type].hidden);

  function node(component: Component) {
    const props = propsOf(component);
    const ring = selected === component.id ? 'outline outline-2 outline-offset-2 outline-accent' : '';
    const select = onSelect ? (event: React.MouseEvent) => { event.stopPropagation(); onSelect(component.id); } : undefined;
    switch (component.type) {
      case 'Button':
        return (
          <button
            key={component.id}
            type="button"
            disabled={props.Enabled === false && !onSelect}
            onClick={(event) => (onSelect ? select?.(event) : onClick?.(component.id))}
            style={{ backgroundColor: String(props.BackgroundColor ?? '#2563eb') }}
            className={`min-h-11 rounded-lg px-4 text-base font-semibold text-white disabled:opacity-50 ${ring}`}
          >
            {String(props.Text ?? '')}
          </button>
        );
      case 'Label':
        return (
          <span key={component.id} onClick={select} style={{ fontSize: Number(props.FontSize ?? 18), color: String(props.TextColor ?? '#111827') }} className={`break-words whitespace-pre-wrap ${ring}`}>
            {String(props.Text ?? '')}
          </span>
        );
      case 'Image': {
        const url = assets[String(props.Picture ?? '')];
        const size = { width: Number(props.Width ?? 120), height: Number(props.Height ?? 120) };
        // eslint-disable-next-line @next/next/no-img-element -- URL ký của media bài, không qua image optimizer
        return url ? <img key={component.id} src={url} alt="" onClick={select} style={size} className={`max-w-full object-contain ${ring}`} /> : (
          <span key={component.id} onClick={select} style={size} className={`grid max-w-full place-items-center rounded-lg border-2 border-dashed border-control text-xs text-muted ${ring}`}>
            {t('noPicture')}
          </span>
        );
      }
      case 'TextBox':
        return (
          <input
            key={component.id}
            value={String(props.Text ?? '')}
            placeholder={String(props.Hint ?? '')}
            readOnly={!onType}
            onClick={select}
            onChange={(event) => onType?.(component.id, event.target.value)}
            className={`h-11 w-full min-w-0 rounded-lg border-2 border-control bg-surface px-3 text-base ${ring}`}
          />
        );
      case 'Slider': {
        const a = Number(props.Min ?? 0);
        const b = Number(props.Max ?? 100);
        return (
          // Ở Designer (`onSelect`) bấm để chọn thành phần: ô trượt không nhận chuột.
          <div key={component.id} onClick={select} className={`w-full ${ring}`}>
            <input
              type="range"
              aria-label={component.id}
              min={Math.min(a, b)}
              max={Math.max(a, b)}
              value={Number(props.Value ?? 0)}
              onChange={(event) => onSlide?.(component.id, Number(event.target.value))}
              className={`h-11 w-full ${onSelect ? 'pointer-events-none' : ''}`}
              tabIndex={onSelect ? -1 : 0}
            />
          </div>
        );
      }
      case 'CheckBox':
        return (
          <label key={component.id} onClick={select} className={`flex min-h-11 items-center gap-2 text-base ${ring}`}>
            <input
              type="checkbox"
              checked={props.Checked === true}
              onChange={(event) => onToggle?.(component.id, event.target.checked)}
              className={`size-5 ${onSelect ? 'pointer-events-none' : ''}`}
              tabIndex={onSelect ? -1 : 0}
            />
            <span className="break-words">{String(props.Text ?? '')}</span>
          </label>
        );
      case 'HorizontalArrangement':
      case 'VerticalArrangement': {
        const children = childrenOf(design, component.id);
        return (
          <div
            key={component.id}
            onClick={select}
            className={`flex min-h-12 gap-2 rounded-lg border border-dashed border-control p-2 ${component.type === 'HorizontalArrangement' ? 'flex-row flex-wrap items-center' : 'flex-col items-start'} ${ring}`}
          >
            {children.length === 0 ? <span className="text-xs text-muted">{t(component.type === 'HorizontalArrangement' ? 'emptyRow' : 'emptyColumn')}</span> : children.map(node)}
          </div>
        );
      }
      default:
        return null;
    }
  }

  return (
    <div className="mx-auto w-full max-w-[320px]">
      <div className="rounded-[28px] border-[6px] border-ink bg-surface p-2 shadow-sm">
        <div className="flex min-h-[420px] flex-col items-start gap-3 overflow-auto rounded-[20px] bg-white p-3" role="group" aria-label={t('screen', { name: screen })}>
          {childrenOf(design, null).filter((component) => !COMPONENT_DEFS[component.type].hidden).map(node)}
        </div>
      </div>
      {hidden.length > 0 ? (
        <ul className="mt-2 flex flex-wrap gap-1.5" aria-label={t('hiddenComponents')}>
          {hidden.map((component) => (
            <li key={component.id}>
              <button
                type="button"
                disabled={!onSelect}
                onClick={() => onSelect?.(component.id)}
                className={`rounded-full border border-control bg-raised px-2.5 py-1 text-xs ${selected === component.id ? 'outline outline-2 outline-accent' : ''}`}
              >
                {component.id}
              </button>
            </li>
          ))}
        </ul>
      ) : null}
    </div>
  );
}
