'use client';

import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { COMPONENT_DEFS, COMPONENT_TYPES, MAX_SCREENS, SCREEN, addComponent, clampSlider, addScreen, parentFor, SPRITES, childrenOf, countBlocks, find, moveComponent, removeComponent, removeScreen, renameComponent, screenDesign, screenOf, screensOf, type Component, type ComponentType, type PropDef, type PropValue, type Project } from './model';
import { ScreenPreview } from './ScreenPreview';

export type Asset = { id: string; kind: 'IMAGE' | 'AUDIO'; url: string | null };

/**
 * Thiết kế màn hình (U20, Figma V2-16): thanh chọn màn hình (thêm, xoá; Nhóm 10 A1), bảng thành phần (thêm), cây thành phần (chọn, dời, xoá), bảng thuộc tính và xem trước màn đang chọn. Chỉ sửa `design` (và đổi tên
 * thành phần thì sửa luôn các khối nhắc tới nó). Ảnh và âm thanh chỉ chọn trong `assets` của bài.
 */
/** `picked` và `onPickScreen` do cha giữ: Designer chỉ được dựng khi ở tab Thiết kế, nên màn đang sửa nằm trong nó sẽ về Screen1 mỗi lần em đi sang tab khác rồi quay lại. */
export function Designer({ project, onChange, assets, selected, onSelect, picked, onPickScreen }: { project: Project; onChange: (project: Project) => void; assets: Asset[]; selected: string | null; onSelect: (id: string | null) => void; picked: string; onPickScreen: (screen: string) => void }) {
  const t = useTranslations('student.learn.appBuilder');
  const [renameError, setRenameError] = useState(false);
  const components = project.design.components;
  const screens = screensOf(project.design);
  // Màn đang sửa: nếu màn đã xoá thì về Screen1.
  const screen = screens.includes(picked) ? picked : SCREEN;
  const onScreen = screenDesign(project.design, screen);
  const found = selected ? find(project.design, selected) : undefined;
  const current = found && screenOf(found) === screen ? found : undefined;
  const assetUrls = Object.fromEntries(assets.filter((asset) => asset.url).map((asset) => [asset.id, asset.url as string]));

  function add(type: ComponentType) {
    const result = addComponent(project, type, parentFor(project.design, type, current, screen), screen);
    if (result.id) {
      onChange(result.project);
      onSelect(result.id);
    }
  }

  function setProp(component: Component, def: PropDef, value: PropValue) {
    const props = { ...component.props };
    if (value === '' && (def.kind === 'image' || def.kind === 'audio')) delete props[def.name];
    else props[def.name] = value;
    // Đổi đầu của thanh trượt thì giá trị đã lưu cũng phải nằm trong khoảng mới (không thì bản xem trước và dự án nói hai số khác nhau).
    if (component.type === 'Slider') {
      const initial = (name: string) => COMPONENT_DEFS.Slider.props.find((p) => p.name === name)?.initial;
      props.Value = clampSlider(props.Min ?? initial('Min'), props.Max ?? initial('Max'), props.Value ?? initial('Value'));
    }
    onChange({ ...project, design: { ...project.design, components: components.map((c) => (c.id === component.id ? { ...c, props } : c)) } });
  }

  function rename(component: Component, to: string) {
    if (to === component.id) return;
    const next = renameComponent(project, component.id, to);
    setRenameError(next === null);
    if (next) {
      onChange(next);
      onSelect(to);
    }
  }

  function row(component: Component, depth: number) {
    return (
      <li key={component.id}>
        <button
          type="button"
          onClick={() => onSelect(component.id)}
          aria-current={selected === component.id ? 'true' : undefined}
          style={{ paddingLeft: 8 + depth * 16 }}
          className={`flex min-h-11 w-full items-center gap-2 rounded-lg py-1 pr-2 text-left text-sm ${selected === component.id ? 'bg-accent-soft font-semibold text-accent-ink' : 'hover:bg-raised'}`}
        >
          <span className="truncate">{component.id}</span>
          <span className="truncate text-xs text-muted">{t(`type.${component.type}`)}</span>
        </button>
        {childrenOf(onScreen, component.id).length > 0 ? <ul>{childrenOf(onScreen, component.id).map((child) => row(child, depth + 1))}</ul> : null}
      </li>
    );
  }

  function pick(name: string) {
    onPickScreen(name);
    onSelect(null);
  }

  function newScreen() {
    const result = addScreen(project);
    if (result.id) {
      onChange(result.project);
      pick(result.id);
    }
  }

  function deleteScreen() {
    if (screen === SCREEN) return;
    const next = removeScreen(project, screen);
    // Hỏi khi mất gì đó: thành phần của màn, hoặc khối (trình xử lý của màn, lệnh mở màn trỏ vào nó, khối nhắc tới thành phần đã xoá).
    const components = onScreen.components.length;
    const blocks = countBlocks(project.blocks) - countBlocks(next.blocks);
    if ((components > 0 || blocks > 0) && !window.confirm(t('removeScreenConfirm', { name: screen, components, blocks }))) return;
    onChange(next);
    pick(SCREEN);
  }

  return (
    <div className="@container min-w-0">
    <div role="group" aria-label={t('screens')} className="mb-3 flex flex-wrap items-center gap-1.5">
      {screens.map((name) => (
        <button
          key={name}
          type="button"
          aria-pressed={name === screen}
          onClick={() => pick(name)}
          className={`min-h-11 rounded-lg border px-3 text-sm font-medium ${name === screen ? 'border-accent bg-accent-soft text-accent-ink' : 'border-control bg-surface hover:bg-raised'}`}
        >
          {name}
        </button>
      ))}
      <button type="button" onClick={newScreen} disabled={screens.length >= MAX_SCREENS} title={screens.length >= MAX_SCREENS ? t('screensFull', { max: MAX_SCREENS }) : undefined} className="min-h-11 rounded-lg border border-control bg-surface px-3 text-sm font-medium hover:bg-raised disabled:opacity-50">
        {t('addScreen')}
      </button>
      {screen !== SCREEN ? (
        <button type="button" onClick={deleteScreen} className="min-h-11 rounded-lg border border-control px-3 text-sm text-negative hover:bg-raised">
          {t('removeScreen')}
        </button>
      ) : null}
    </div>
    <div className="grid min-w-0 gap-4 @3xl:grid-cols-[220px_minmax(0,1fr)_260px]">
      <div className="contents @3xl:flex @3xl:flex-col @3xl:gap-4">
        <section aria-label={t('palette')} className="order-1 min-w-0 @3xl:order-none">
          <h3 className="mb-1.5 text-sm font-semibold">{t('palette')}</h3>
          <div className="flex gap-1.5 overflow-x-auto pb-1 @3xl:flex-wrap @3xl:overflow-visible @3xl:pb-0">
            {COMPONENT_TYPES.map((type) => (
              <button key={type} type="button" disabled={SPRITES.includes(type) && !onScreen.components.some((c) => c.type === 'Canvas')} onClick={() => add(type)} className="min-h-11 shrink-0 whitespace-nowrap disabled:opacity-40 rounded-lg border border-control bg-surface px-2.5 text-sm font-medium hover:bg-raised focus-visible:outline-2 focus-visible:outline-accent">
                {t(`type.${type}`)}
              </button>
            ))}
          </div>
        </section>
        <section aria-label={t('tree')} className="order-3 min-w-0 @3xl:order-none">
          <h3 className="mb-1.5 text-sm font-semibold">{t('tree')}</h3>
          <ul className="rounded-lg border border-control bg-surface p-1">
            <li className="px-2 py-1 text-sm font-semibold">{screen}</li>
            {childrenOf(onScreen, null).map((component) => row(component, 1))}
          </ul>
        </section>
      </div>

      <div className="order-2 min-w-0 @3xl:order-none">
        <ScreenPreview design={onScreen} screen={screen} propsOf={(component) => ({ ...Object.fromEntries(COMPONENT_DEFS[component.type].props.map((def) => [def.name, def.initial])), ...component.props })} assets={assetUrls} selected={selected} onSelect={onSelect} />
      </div>

      <section aria-label={t('properties')} className="order-4 rounded-lg border border-control bg-surface p-3 @3xl:order-none">
        <h3 className="mb-2 text-sm font-semibold">{current ? t('propertiesOf', { name: current.id }) : t('properties')}</h3>
        {current ? (
          <div className="flex flex-col gap-3">
            <label className="flex flex-col gap-1 text-sm">
              {t('name')}
              <input
                key={current.id}
                defaultValue={current.id}
                maxLength={25}
                onBlur={(event) => rename(current, event.target.value.trim())}
                onKeyDown={(event) => event.key === 'Enter' && event.currentTarget.blur()}
                className="h-10 rounded-lg border-2 border-control bg-white px-2"
              />
              {renameError ? <span role="alert" className="text-xs text-negative">{t('nameInvalid')}</span> : null}
            </label>
            {current.type === 'TinyDB' ? <p className="text-xs text-muted">{t('tinyDbNote')}</p> : null}
            {COMPONENT_DEFS[current.type].props.filter((def) => !def.runtime).map((def) => (
              <PropField key={def.name} component={current} def={def} assets={assets} onChange={(value) => setProp(current, def, value)} />
            ))}
            <div className="flex flex-wrap gap-2">
              <button type="button" onClick={() => onChange(moveComponent(project, current.id, -1))} className="min-h-11 rounded-lg border border-control px-3 text-sm hover:bg-raised">{t('moveUp')}</button>
              <button type="button" onClick={() => onChange(moveComponent(project, current.id, 1))} className="min-h-11 rounded-lg border border-control px-3 text-sm hover:bg-raised">{t('moveDown')}</button>
              <button
                type="button"
                onClick={() => {
                  onChange(removeComponent(project, current.id));
                  onSelect(null);
                }}
                className="min-h-11 rounded-lg border border-control px-3 text-sm text-negative hover:bg-raised"
              >
                {t('delete')}
              </button>
            </div>
          </div>
        ) : (
          <p className="text-sm text-muted">{t('pickComponent')}</p>
        )}
      </section>
    </div>
    </div>
  );
}

function PropField({ component, def, assets, onChange }: { component: Component; def: PropDef; assets: Asset[]; onChange: (value: PropValue) => void }) {
  const t = useTranslations('student.learn.appBuilder');
  const value = component.props[def.name] ?? def.initial;
  const label = t(`prop.${def.name}`);
  if (def.kind === 'bool') {
    return (
      <label className="flex items-center gap-2 text-sm">
        <input type="checkbox" checked={value === true} onChange={(event) => onChange(event.target.checked)} className="size-5" />
        {label}
      </label>
    );
  }
  if (def.kind === 'image' || def.kind === 'audio') {
    const options = assets.filter((asset) => asset.kind === (def.kind === 'image' ? 'IMAGE' : 'AUDIO'));
    return (
      <label className="flex flex-col gap-1 text-sm">
        {label}
        <select value={String(component.props[def.name] ?? '')} onChange={(event) => onChange(event.target.value)} className="h-10 rounded-lg border-2 border-control bg-white px-2">
          <option value="">{t('none')}</option>
          {options.map((asset, index) => (
            <option key={asset.id} value={asset.id}>
              {t(def.kind === 'image' ? 'imageN' : 'audioN', { n: index + 1 })}
            </option>
          ))}
        </select>
      </label>
    );
  }
  if (def.kind === 'color') {
    return (
      <label className="flex items-center justify-between gap-2 text-sm">
        {label}
        <input type="color" value={String(value)} onChange={(event) => onChange(event.target.value)} className="h-10 w-14 rounded border-2 border-control" />
      </label>
    );
  }
  if (def.kind === 'int') {
    return (
      <label className="flex flex-col gap-1 text-sm">
        {label} ({def.min}–{def.max})
        <input
          type="number"
          inputMode="numeric"
          min={def.min}
          max={def.max}
          value={Number(value)}
          onChange={(event) => {
            const n = Math.round(Number(event.target.value));
            if (Number.isFinite(n)) onChange(Math.min(def.max ?? n, Math.max(def.min ?? n, n)));
          }}
          className="h-10 rounded-lg border-2 border-control bg-white px-2"
        />
      </label>
    );
  }
  return (
    <label className="flex flex-col gap-1 text-sm">
      {label}
      <input value={String(value)} maxLength={def.max ?? 500} onChange={(event) => onChange(event.target.value)} className="h-10 rounded-lg border-2 border-control bg-white px-2" />
    </label>
  );
}
