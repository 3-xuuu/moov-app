'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState, type ReactNode } from 'react';
import { api } from '@/shared/api/http';
import { DEFAULT_LAYOUT, HOME_REQUIRED, layoutOf, MAX_TABS, move, setMenuHidden, shown, TAB_ITEMS, type AppLayout, type HomeBlock, type MenuItem, type TabItem } from '@/shared/appLayout';
import { Button } from '@/shared/ui/Button';
import { ArrowDownIcon, ArrowUpIcon, SaveIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { Switch } from '@/shared/ui/Switch';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

const LAYOUT_KEY = ['admin', 'branding', 'layout'] as const;
const LAYOUT_URL = '/api/admin/branding/layout';

/** Bố cục app học sinh (Nhóm 14, U6): bật tắt, đổi thứ tự, chọn kiểu. Có nút lên xuống thay cho kéo thả để dùng được bằng bàn phím và trên điện thoại. */
export function AppLayoutEditor() {
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const saved = useQuery({ queryKey: LAYOUT_KEY, queryFn: async () => layoutOf(await api.get<unknown>(LAYOUT_URL)) });
  // Có dữ liệu là giữ form: tải lại ngầm mà lỗi (rớt mạng) không được xoá bản nháp.
  if (saved.data) return <Editor saved={saved.data} />;
  if (saved.isError) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{errorText(saved.error)}</Notice>
        <Button onClick={() => saved.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }
  return <p className="text-sm text-muted">{tCommon('loading')}</p>;
}

function Editor({ saved }: { saved: AppLayout }) {
  const t = useTranslations('centerAdmin.branding.layout');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [draft, setDraft] = useState(saved);
  const save = useMutation({
    mutationFn: () => api.put<unknown>(LAYOUT_URL, draft),
    onSuccess: (data) => queryClient.setQueryData(LAYOUT_KEY, layoutOf(data)),
  });
  const edit = (next: AppLayout) => {
    save.reset();
    setDraft(next);
  };
  const { home, menu, tabs } = draft;
  const toggleTab = (tab: TabItem, on: boolean) => edit({ ...draft, tabs: on ? [...tabs, tab] : tabs.filter((code) => code !== tab) });
  const menuHides = (tab: TabItem) => (menu.hidden as readonly string[]).includes(tab);

  return (
    <>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="min-w-0">
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('layout')}</h1>
          <p className="mt-1 max-w-[640px] text-sm text-muted">{t('subtitle')}</p>
        </div>
        <div className="flex flex-wrap items-center gap-3">
          {save.isSuccess ? (
            <span role="status" className="text-sm text-positive">
              {t('saved')}
            </span>
          ) : null}
          <Button onClick={() => edit(DEFAULT_LAYOUT)}>{t('reset')}</Button>
          <Button variant="primary" pending={save.isPending} onClick={() => save.mutate()}>
            <SaveIcon />
            {t('save')}
          </Button>
        </div>
      </div>
      {save.isError ? (
        <div className="mt-4">
          <Notice tone="error">{errorText(save.error)}</Notice>
        </div>
      ) : null}

      <div className="mt-6 grid gap-6 xl:grid-cols-[minmax(0,1fr)_320px]">
        <div className="grid min-w-0 gap-4 lg:grid-cols-2 lg:items-start">
          <Card title={t('home.title')} hint={t('home.hint')}>
            <Rows
              items={home.order}
              nameOf={(code) => t(`home.${code}`)}
              onMove={(code, step) => edit({ ...draft, home: { ...home, order: move(home.order, code, step) } })}
              control={(code) =>
                HOME_REQUIRED.includes(code) ? null : { on: !home.hidden.includes(code), set: (on) => edit({ ...draft, home: { ...home, hidden: on ? home.hidden.filter((item) => item !== code) : [...home.hidden, code] } }) }
              }
            />
          </Card>
          <Card title={t('menu.title')} hint={t('menu.hint')}>
            <Rows
              items={menu.order}
              nameOf={(code) => t(`item.${code}`)}
              onMove={(code, step) => edit({ ...draft, menu: { ...menu, order: move(menu.order, code, step) } })}
              control={(code: MenuItem) => ({ on: !menu.hidden.includes(code), set: (on) => edit(setMenuHidden(draft, code, !on)), hint: code === 'showcase' ? t('showcaseHint') : undefined })}
            />
          </Card>
          <Card title={t('bar.title')} hint={t('bar.hint', { max: MAX_TABS })}>
            <Rows
              // Mục đang chọn đứng trước theo đúng thứ tự trên thanh; mục chưa chọn ở dưới và không có thứ tự.
              items={[...tabs, ...TAB_ITEMS.filter((tab) => !tabs.includes(tab))]}
              sortable={tabs.length}
              nameOf={(tab) => t(`item.${tab}`)}
              onMove={(tab, step) => edit({ ...draft, tabs: move(tabs, tab, step) })}
              control={(tab) => {
                const on = tabs.includes(tab);
                const full = !on && tabs.length >= MAX_TABS;
                return {
                  on,
                  set: (next) => toggleTab(tab, next),
                  // Thanh dưới phải còn ít nhất một mục.
                  locked: menuHides(tab) || full || (on && tabs.length === 1),
                  hint: menuHides(tab) ? t('bar.hidden') : full ? t('bar.full', { max: MAX_TABS }) : undefined,
                };
              }}
            />
          </Card>
          <div className="flex flex-col gap-4">
            <Card title={t('map.title')}>
              <Choice label={t('map.title')} value={draft.map} options={['NAMED', 'NUMBERS']} nameOf={(value) => t(`map.${value}`)} onChange={(map) => edit({ ...draft, map })} />
            </Card>
            <Card title={t('lesson.title')} hint={t('lesson.hint')}>
              <Choice label={t('lesson.title')} value={draft.lesson} options={['NARROW', 'WIDE']} nameOf={(value) => t(`lesson.${value}`)} onChange={(lesson) => edit({ ...draft, lesson })} />
            </Card>
          </div>
        </div>
        <LayoutPreview layout={draft} />
      </div>
    </>
  );
}

function Card({ title, hint, children }: { title: string; hint?: string; children: ReactNode }) {
  return (
    <section aria-label={title} className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <h2 className="text-base font-semibold">{title}</h2>
      {hint ? <p className="mt-1 text-sm text-muted">{hint}</p> : null}
      <div className="mt-3">{children}</div>
    </section>
  );
}

type Control = { on: boolean; set: (on: boolean) => void; locked?: boolean; hint?: string } | null;

/** Danh sách xếp được: nút lên xuống, tên, công tắc (`control` trả null là mục luôn có). `sortable`: chỉ bấy nhiêu mục đầu có thứ tự. */
function Rows<T extends string>({ items, sortable = items.length, nameOf, onMove, control }: { items: readonly T[]; sortable?: number; nameOf: (item: T) => string; onMove: (item: T, step: -1 | 1) => void; control: (item: T) => Control }) {
  const t = useTranslations('centerAdmin.branding.layout');
  const arrow = 'grid size-11 place-items-center rounded-[var(--radius-control)] text-muted hover:bg-raised hover:text-ink focus-visible:outline-2 focus-visible:outline-accent aria-disabled:cursor-not-allowed aria-disabled:opacity-30';
  return (
    <ul className="divide-y divide-border">
      {items.map((item, index) => {
        const name = nameOf(item);
        const state = control(item);
        const first = index === 0;
        const last = index >= sortable - 1;
        return (
          <li key={item} className="flex min-h-14 items-center gap-2 py-1">
            {index < sortable ? (
              <span className="flex flex-none">
                {/* `aria-disabled` chứ không `disabled`: đưa mục lên tới đầu mà nút tắt hẳn thì mất tiêu điểm bàn phím. */}
                <button type="button" aria-label={t('up', { name })} aria-disabled={first} onClick={() => (first ? undefined : onMove(item, -1))} className={arrow}>
                  <ArrowUpIcon />
                </button>
                <button type="button" aria-label={t('down', { name })} aria-disabled={last} onClick={() => (last ? undefined : onMove(item, 1))} className={arrow}>
                  <ArrowDownIcon />
                </button>
              </span>
            ) : null}
            <div className="min-w-0 flex-1">
              {state ? (
                <Switch label={name} hint={state.hint} checked={state.on} disabled={state.locked} onChange={state.set} />
              ) : (
                <p className="flex items-center justify-between gap-4 text-[15px] font-medium">
                  {name}
                  <span className="text-[13px] font-normal text-muted">{t('always')}</span>
                </p>
              )}
            </div>
          </li>
        );
      })}
    </ul>
  );
}

function Choice<T extends string>({ label, value, options, nameOf, onChange }: { label: string; value: T; options: readonly T[]; nameOf: (value: T) => string; onChange: (value: T) => void }) {
  return (
    <div role="group" aria-label={label} className="grid gap-2 sm:grid-cols-2">
      {options.map((option) => (
        <button
          key={option}
          type="button"
          aria-pressed={value === option}
          onClick={() => onChange(option)}
          className={`min-h-12 rounded-[var(--radius-control)] border-2 px-3 py-2 text-left text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${value === option ? 'border-accent bg-accent-soft' : 'border-border hover:border-control'}`}
        >
          {nameOf(option)}
        </button>
      ))}
    </div>
  );
}

/** Sơ đồ trang chủ và thanh dưới trên điện thoại theo bản nháp. Là sơ đồ, không phải màn thật. */
function LayoutPreview({ layout }: { layout: AppLayout }) {
  const t = useTranslations('centerAdmin.branding.layout');
  const blocks: HomeBlock[] = shown(layout.home);
  const bar = [t('previewHome'), ...layout.tabs.map((tab) => t(`item.${tab}`)), t('previewMe')];
  return (
    <figure className="min-w-0 rounded-[var(--radius-card)] border border-border bg-surface p-5 xl:sticky xl:top-4 xl:self-start">
      <figcaption className="text-base font-semibold">{t('preview')}</figcaption>
      <div aria-hidden="true" data-testid="layout-preview" className="mx-auto mt-4 flex h-[440px] w-[240px] flex-col overflow-hidden rounded-[32px] border-[7px] border-ink bg-raised">
        <div className="flex min-h-0 flex-1 flex-col gap-2 p-3">
          <span className="h-24 flex-none rounded-xl bg-accent" />
          <span className="grid flex-none grid-cols-2 gap-2">
            <span className="h-14 rounded-xl border border-border bg-surface" />
            <span className="h-14 rounded-xl border border-border bg-surface" />
          </span>
          {blocks.map((block) => (
            <span key={block} className="grid h-12 flex-none place-items-center rounded-xl border border-border bg-surface px-2 text-center text-xs font-medium">
              {t(`home.${block}`)}
            </span>
          ))}
        </div>
        <div className="flex h-14 flex-none items-center gap-0.5 border-t border-border bg-surface px-1">
          {bar.map((name) => (
            <span key={name} className="min-w-0 flex-1 text-center text-[10px] leading-tight font-medium">
              {name}
            </span>
          ))}
        </div>
      </div>
    </figure>
  );
}
