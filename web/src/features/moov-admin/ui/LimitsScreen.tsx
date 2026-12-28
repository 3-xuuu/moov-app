'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useId, useMemo, useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { SettingsRow } from '@/shared/ui/SettingsRow';
import { Switch } from '@/shared/ui/Switch';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { LIMITS, LIMIT_GROUPS, limitId, type LimitGroup, type LimitItem } from '../limits';
import { SETTINGS_KEY } from './SettingsScreen';

type Setting = components['schemas']['Setting'];
type Draft = Record<string, string | boolean>;

const factorOf = (item: LimitItem) => item.factor ?? 1;

/** Giá trị lưu (byte, mili giây) sang số hiện trên màn (MB, phút), tối đa hai số lẻ. */
function toShown(item: LimitItem, stored: unknown): string | boolean {
  if (item.kind === 'bool') return stored === true;
  if (item.kind === 'list') return Array.isArray(stored) ? stored.join(', ') : '';
  if (item.kind === 'text') return typeof stored === 'string' ? stored : '';
  return typeof stored === 'number' ? String(Math.round((stored / factorOf(item)) * 100) / 100) : '';
}

/** Giá trị đang lưu của một ô: cả setting, hay một trường của setting dạng object. */
function storedOf(item: LimitItem, value: unknown): unknown {
  if (!item.part) return value;
  return value !== null && typeof value === 'object' ? (value as Record<string, unknown>)[item.part] : undefined;
}

/** Chữ trong ô sang giá trị lưu; null khi ô trống hay không đọc được. */
function toStored(item: LimitItem, shown: string): number | string | number[] | null {
  const text = shown.trim();
  if (item.kind === 'text') return text === '' && !item.optional ? null : text.replace(/\s*,\s*/g, ',');
  if (item.kind === 'list') {
    const numbers = text.split(',').map((part) => part.trim());
    return numbers.every((part) => /^-?\d+$/.test(part)) ? numbers.map(Number) : null;
  }
  const number = Number(text);
  if (text === '' || !Number.isFinite(number)) return null;
  return Math.round(number * factorOf(item));
}

/**
 * Giới hạn và hạn mức của Moov (platform_settings dạng số nguyên, bật tắt, dãy số hay chữ ngắn), dựng từ danh sách `LIMITS`: mỗi nhóm một panel và một
 * nút Lưu, chỉ gửi ô đã đổi. Api kiểm lại từng giá trị (SettingValidator) nên giá trị ngoài khoảng bị từ chối ngay ở nút Lưu.
 */
export function LimitsScreen() {
  const t = useTranslations('moovAdmin.limits');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const searchId = useId();
  const [query, setQuery] = useState('');
  const settings = useQuery({ queryKey: SETTINGS_KEY, queryFn: () => api.get<Setting[]>('/api/moov-admin/settings') });
  const byKey = useMemo(() => new Map((settings.data ?? []).map((s) => [s.key ?? '', s])), [settings.data]);

  const needle = query.trim().toLocaleLowerCase();
  const visible = (item: LimitItem) => needle === '' || t(`items.${limitId(item)}`).toLocaleLowerCase().includes(needle) || item.key.includes(needle);

  const groups = LIMIT_GROUPS.map((group) => ({ group, items: LIMITS.filter((item) => item.group === group) }));
  const shown = groups.filter(({ items }) => items.some(visible));

  return (
    <>
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
      <p className="mt-1 max-w-[640px] text-sm text-muted">{t('subtitle')}</p>
      <div className="mt-6 max-w-[360px]">
        <label htmlFor={searchId} className="mb-2 block text-sm font-medium">
          {t('search')}
        </label>
        <input
          id={searchId}
          type="search"
          value={query}
          onChange={(event) => setQuery(event.target.value)}
          aria-describedby={`${searchId}-hint`}
          className="block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track"
        />
        <p id={`${searchId}-hint`} className="mt-1.5 text-xs text-muted">
          {t('searchHint')}
        </p>
      </div>
      <div className="mt-8 flex max-w-[1040px] flex-col gap-8">
        {settings.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : settings.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(settings.error)}</Notice>
            <Button onClick={() => settings.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : shown.length === 0 ? (
          <p role="status" className="text-sm text-muted">
            {t('empty')}
          </p>
        ) : (
          shown.map(({ group, items }) => (
            // Đổi mốc cập nhật thì dựng lại form: ô nhập lấy lại giá trị vừa lưu từ máy chủ.
            <LimitGroupPanel key={`${group}:${items.map((item) => byKey.get(item.key)?.updatedAt ?? '').join('|')}`} group={group} items={items} visible={visible} byKey={byKey} />
          ))
        )}
      </div>
    </>
  );
}

function LimitGroupPanel({ group, items, visible, byKey }: { group: LimitGroup; items: LimitItem[]; visible: (item: LimitItem) => boolean; byKey: Map<string, Setting> }) {
  const t = useTranslations('moovAdmin.limits');
  const ts = useTranslations('moovAdmin.settings');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [draft, setDraft] = useState<Draft>(() => Object.fromEntries(items.map((item) => [limitId(item), toShown(item, storedOf(item, byKey.get(item.key)?.value))])));

  const mutation = useMutation({
    mutationFn: (pairs: Array<[string, unknown]>) => Promise.all(pairs.map(([key, value]) => api.put<Setting>(`/api/moov-admin/settings/${key}`, { value }))),
    // Mỗi khoá là một lần gọi riêng: một khoá bị từ chối thì khoá khác vẫn đã lưu. Luôn đọc lại để mốc cập nhật đúng.
    onSettled: () => queryClient.invalidateQueries({ queryKey: SETTINGS_KEY }),
  });

  // Theo khoá setting chứ không theo ô: các trường của một setting dạng object gộp thành một lần lưu.
  const changed = new Map<string, unknown>();
  let invalid = false;
  for (const item of items) {
    const current = draft[limitId(item)];
    const whole = byKey.get(item.key)?.value;
    const stored = storedOf(item, whole);
    if (item.kind === 'bool') {
      if (current !== (stored === true)) changed.set(item.key, current === true);
      continue;
    }
    const next = toStored(item, String(current ?? ''));
    if (next === null) invalid = true;
    else if (JSON.stringify(next) !== JSON.stringify(stored)) changed.set(item.key, item.part ? { ...((changed.get(item.key) ?? whole) as object), [item.part]: next } : next);
  }
  const changes = [...changed];

  const updatedAt = items
    .map((item) => byKey.get(item.key)?.updatedAt)
    .filter((date): date is string => Boolean(date))
    .sort()
    .at(-1);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!invalid && changes.length > 0) mutation.mutate(changes);
  }

  const shownItems = items.filter(visible);
  return (
    <SettingsRow title={t(`groups.${group}.title`)} hint={t(`groups.${group}.hint`)}>
      <form onSubmit={submit} className="flex flex-col gap-4">
        {mutation.isError ? (
          <Notice tone="error">
            {errorText(mutation.error)} {ts('partialHint')}
          </Notice>
        ) : null}
        {invalid ? <Notice tone="error">{t('invalid')}</Notice> : null}
        <div className="grid gap-x-6 gap-y-4 sm:grid-cols-2">
          {shownItems.map((item) =>
            item.kind === 'bool' ? (
              <div key={limitId(item)} className="sm:col-span-2">
                <Switch label={t(`items.${limitId(item)}`)} checked={draft[limitId(item)] === true} onChange={(checked) => setDraft((d) => ({ ...d, [limitId(item)]: checked }))} />
              </div>
            ) : (
              <LimitField key={limitId(item)} item={item} label={t(`items.${limitId(item)}`)} unit={item.unit ? t(`units.${item.unit}`) : undefined} value={String(draft[limitId(item)] ?? '')} onChange={(value) => setDraft((d) => ({ ...d, [limitId(item)]: value }))} />
            ),
          )}
        </div>
        <div className="flex flex-wrap items-center justify-end gap-3">
          {mutation.isSuccess ? (
            <span role="status" className="text-sm text-positive">
              {ts('saved')}
            </span>
          ) : updatedAt ? (
            <span className="text-xs text-muted">{ts('updated', { date: format.dateTime(new Date(updatedAt), { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' }) })}</span>
          ) : null}
          <Button type="submit" variant="secondary" pending={mutation.isPending} disabled={invalid || changes.length === 0}>
            {ts('save')}
          </Button>
        </div>
      </form>
    </SettingsRow>
  );
}

function LimitField({ item, label, unit, value, onChange }: { item: LimitItem; label: string; unit?: string; value: string; onChange: (value: string) => void }) {
  const id = useId();
  return (
    <div>
      <label htmlFor={id} className="mb-2 block text-sm font-medium">
        {label}
      </label>
      <div className="flex items-center gap-2">
        <input
          id={id}
          name={limitId(item)}
          {...(item.kind === 'int' ? { type: 'number', inputMode: 'decimal' as const, min: 0, step: 'any' } : { type: 'text', autoComplete: 'off', spellCheck: false })}
          value={value}
          onChange={(event) => onChange(event.target.value)}
          className="num block h-10 w-full max-w-[200px] rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors focus:border-accent focus:ring-2 focus:ring-accent-track"
        />
        {unit ? <span className="text-sm text-muted">{unit}</span> : null}
      </div>
    </div>
  );
}
