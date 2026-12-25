'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useId, useState, type Dispatch, type FormEvent, type ReactNode, type SetStateAction } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { SettingsRow } from '@/shared/ui/SettingsRow';
import { Switch } from '@/shared/ui/Switch';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Rewards = components['schemas']['RewardsAdmin'];
type Quest = components['schemas']['QuestAdmin'];
type Item = components['schemas']['ItemAdmin'];

const REWARDS_KEY = ['moov-admin', 'rewards'] as const;
const CATEGORIES = ['OUTFIT', 'FRAME', 'THEME'] as const;
const SELECT = 'h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base sm:text-sm';

/** Chữ trong ô số sang số nguyên trong khoảng cho phép (trùng `RewardCatalogController`); null khi chưa hợp lệ. */
function whole(text: string, max: number): number | null {
  const value = /^\d+$/.test(text.trim()) ? Number(text) : 0;
  return value >= 1 && value <= max ? value : null;
}

/** Nhiệm vụ mỗi ngày và vật phẩm cửa hàng của học sinh: sửa số, điều kiện và bật tắt của dòng có sẵn (thêm món mới cần hình nên đi bằng bản phát hành). */
export function RewardsPanels() {
  const t = useTranslations('moovAdmin.settings');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const rewards = useQuery({ queryKey: REWARDS_KEY, queryFn: () => api.get<Rewards>('/api/moov-admin/rewards') });

  if (rewards.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (rewards.isError) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{errorText(rewards.error)}</Notice>
        <Button onClick={() => rewards.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }
  return (
    <>
      <SettingsRow title={t('quests.title')} hint={t('quests.hint')}>
        <QuestsForm quests={rewards.data.quests ?? []} />
      </SettingsRow>
      <SettingsRow title={t('shopItems.title')} hint={t('shopItems.hint')}>
        <ItemsForm items={rewards.data.items ?? []} badges={rewards.data.badges ?? []} />
      </SettingsRow>
    </>
  );
}

interface Change {
  key: string;
  body: unknown;
  /** Bản nháp lúc bấm Lưu: lưu xong chỉ bỏ đúng bản này, sửa tiếp trong lúc đang lưu thì giữ. */
  draft: object;
}

/** Lưu các dòng đã đổi, mỗi dòng một lần PUT. Đọc lại máy chủ XONG mới bỏ bản nháp, để ô nhập không nhảy về giá trị cũ. */
function useSaveRows<D extends object>(kind: 'quests' | 'items', setDrafts: Dispatch<SetStateAction<Record<string, D>>>) {
  const queryClient = useQueryClient();
  const refresh = () => queryClient.invalidateQueries({ queryKey: REWARDS_KEY });
  return useMutation({
    mutationFn: (rows: Change[]) => Promise.all(rows.map((row) => api.put(`/api/moov-admin/rewards/${kind}/${row.key}`, row.body))),
    onSuccess: async (_data, rows) => {
      await refresh();
      const saved = new Map(rows.map((row) => [row.key, row.draft]));
      setDrafts((all) => Object.fromEntries(Object.entries(all).filter(([key, draft]) => saved.get(key) !== draft)));
    },
    onError: refresh,
  });
}

function PanelForm({ mutation, invalid, changes, children }: { mutation: ReturnType<typeof useSaveRows>; invalid: boolean; changes: Change[]; children: ReactNode }) {
  const t = useTranslations('moovAdmin.settings');
  const errorText = useErrorMessage();

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!invalid && changes.length > 0) mutation.mutate(changes);
  }

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4">
      {mutation.isError ? (
        <Notice tone="error">
          {errorText(mutation.error)} {t('partialHint')}
        </Notice>
      ) : null}
      {invalid ? <Notice tone="error">{t('rewardsInvalid')}</Notice> : null}
      {children}
      <div className="flex flex-wrap items-center justify-end gap-3">
        {mutation.isSuccess && changes.length === 0 ? (
          <span role="status" className="text-sm text-positive">
            {t('saved')}
          </span>
        ) : null}
        <Button type="submit" variant="secondary" pending={mutation.isPending} disabled={invalid || changes.length === 0}>
          {t('save')}
        </Button>
      </div>
    </form>
  );
}

interface QuestDraft {
  target: string;
  pct: string;
  reward: string;
  enabled: boolean;
}

function QuestsForm({ quests }: { quests: Quest[] }) {
  const t = useTranslations('moovAdmin.settings.quests');
  const tKind = useTranslations('student.quests.kind');
  const [drafts, setDrafts] = useState<Record<string, QuestDraft>>({});
  const mutation = useSaveRows('quests', setDrafts);

  const stored = (q: Quest): QuestDraft => ({ target: String(q.target ?? ''), pct: String(q.thresholdPct ?? ''), reward: String(q.rewardEnergy ?? ''), enabled: q.enabled === true });
  let invalid = false;
  const changes: Change[] = [];
  for (const quest of quests) {
    const draft = drafts[quest.key ?? ''];
    if (!draft) continue;
    const speaking = quest.kind === 'SPEAKING';
    const body = { target: whole(draft.target, 100), thresholdPct: speaking ? whole(draft.pct, 100) : null, rewardEnergy: whole(draft.reward, 1000), enabled: draft.enabled };
    if (body.target === null || body.rewardEnergy === null || (speaking && body.thresholdPct === null)) invalid = true;
    else if (body.target !== quest.target || body.thresholdPct !== (quest.thresholdPct ?? null) || body.rewardEnergy !== quest.rewardEnergy || body.enabled !== quest.enabled) changes.push({ key: quest.key ?? '', body, draft });
  }

  return (
    <PanelForm mutation={mutation} invalid={invalid} changes={changes}>
      <ul className="divide-y divide-border">
        {quests.map((quest) => {
          const key = quest.key ?? '';
          const draft = drafts[key] ?? stored(quest);
          const set = (change: Partial<QuestDraft>) => setDrafts((all) => ({ ...all, [key]: { ...draft, ...change } }));
          const name = tKind(quest.kind as 'SPEAKING', { count: whole(draft.target, 100) ?? 0, pct: whole(draft.pct, 100) ?? 0 });
          return (
            <li key={key} className="py-3 first:pt-0 last:pb-0">
              <Switch label={name} checked={draft.enabled} onChange={(enabled) => set({ enabled })} />
              <div className="mt-2 grid grid-cols-2 gap-3 sm:grid-cols-3">
                <TextField label={t('target')} type="number" inputMode="numeric" min={1} max={100} step={1} value={draft.target} onChange={(e) => set({ target: e.target.value })} className="num" />
                <TextField label={t('reward')} type="number" inputMode="numeric" min={1} max={1000} step={1} value={draft.reward} onChange={(e) => set({ reward: e.target.value })} className="num" />
                {quest.kind === 'SPEAKING' ? (
                  <TextField label={t('threshold')} type="number" inputMode="numeric" min={1} max={100} step={1} value={draft.pct} onChange={(e) => set({ pct: e.target.value })} className="num" />
                ) : null}
              </div>
            </li>
          );
        })}
      </ul>
    </PanelForm>
  );
}

interface ItemDraft {
  price: string;
  level: string;
  badge: string;
  enabled: boolean;
}

function ItemsForm({ items, badges }: { items: Item[]; badges: string[] }) {
  const t = useTranslations('moovAdmin.settings.shopItems');
  const tShop = useTranslations('student.shop');
  const tBadges = useTranslations('student.badges');
  const categoryId = useId();
  const [category, setCategory] = useState<string>(CATEGORIES[0]);
  const [drafts, setDrafts] = useState<Record<string, ItemDraft>>({});
  const mutation = useSaveRows('items', setDrafts);

  const stored = (i: Item): ItemDraft => ({ price: String(i.price ?? ''), level: String(i.requiredLevel ?? ''), badge: i.requiredBadge ?? '', enabled: i.enabled === true });
  let invalid = false;
  // Tính trên MỌI loại chứ không riêng loại đang xem: đổi loại xong bấm Lưu vẫn lưu đủ.
  const changes: Change[] = [];
  for (const item of items) {
    const draft = drafts[item.key ?? ''];
    if (!draft) continue;
    const body = { price: whole(draft.price, 100_000), requiredLevel: whole(draft.level, 100), requiredBadge: draft.badge || null, enabled: draft.enabled };
    if (body.price === null || body.requiredLevel === null) invalid = true;
    else if (body.price !== item.price || body.requiredLevel !== item.requiredLevel || body.requiredBadge !== (item.requiredBadge ?? null) || body.enabled !== item.enabled) changes.push({ key: item.key ?? '', body, draft });
  }

  return (
    <PanelForm mutation={mutation} invalid={invalid} changes={changes}>
      <div className="max-w-[280px]">
        <label htmlFor={categoryId} className="mb-2 block text-sm font-medium">
          {tShop('categories')}
        </label>
        <select id={categoryId} value={category} onChange={(e) => setCategory(e.target.value)} className={SELECT}>
          {CATEGORIES.map((value) => (
            <option key={value} value={value}>
              {tShop(`category.${value}`)}
            </option>
          ))}
        </select>
      </div>
      <ul className="divide-y divide-border">
        {items
          .filter((item) => item.category === category)
          .map((item) => {
            const key = item.key ?? '';
            const draft = drafts[key] ?? stored(item);
            const set = (change: Partial<ItemDraft>) => setDrafts((all) => ({ ...all, [key]: { ...draft, ...change } }));
            // Món mới thêm bằng migration mà web chưa có tên thì hiện khoá.
            const name = tShop.has(`items.${key}.name` as 'items.frame-neon.name') ? tShop(`items.${key}.name` as 'items.frame-neon.name') : key;
            return (
              <li key={key} className="py-3">
                <Switch label={name} checked={draft.enabled} onChange={(enabled) => set({ enabled })} />
                <div className="mt-2 grid grid-cols-2 gap-3 sm:grid-cols-[1fr_1fr_2fr]">
                  <TextField label={t('price')} type="number" inputMode="numeric" min={1} max={100000} step={1} value={draft.price} onChange={(e) => set({ price: e.target.value })} className="num" />
                  <TextField label={t('level')} type="number" inputMode="numeric" min={1} max={100} step={1} value={draft.level} onChange={(e) => set({ level: e.target.value })} className="num" />
                  <div className="col-span-2 sm:col-span-1">
                    <label htmlFor={`${categoryId}-${key}`} className="mb-2 block text-sm font-medium">
                      {t('badge')}
                    </label>
                    <select id={`${categoryId}-${key}`} value={draft.badge} onChange={(e) => set({ badge: e.target.value })} className={SELECT}>
                      <option value="">{t('noBadge')}</option>
                      {badges.map((badge) => (
                        <option key={badge} value={badge}>
                          {tBadges.has(`${badge}.name` as 'WEEK_TOP3.name') ? tBadges(`${badge}.name` as 'WEEK_TOP3.name') : badge}
                        </option>
                      ))}
                    </select>
                  </div>
                </div>
              </li>
            );
          })}
      </ul>
    </PanelForm>
  );
}
