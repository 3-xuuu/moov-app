'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useId, type FormEvent, type ReactNode } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { SettingsRow } from '@/shared/ui/SettingsRow';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Setting = components['schemas']['Setting'];
type Values = Record<string, unknown>;

const SETTINGS_KEY = ['moov-admin', 'settings'] as const;
const GB = 1024 ** 3;

// Giá trị setting là JSON không có kiểu (api trả JsonNode): đọc qua các hàm kiểm tra, không ép kiểu.
function asObject(value: unknown): Values {
  return value !== null && typeof value === 'object' && !Array.isArray(value) ? Object.fromEntries(Object.entries(value)) : {};
}
function asInt(value: unknown): number | undefined {
  return typeof value === 'number' && Number.isInteger(value) ? value : undefined;
}
function int(form: FormData, name: string): number {
  return Number.parseInt(String(form.get(name) ?? ''), 10);
}

/**
 * Cài đặt của Moov (platform_settings). Mỗi nhóm một panel và một nút Lưu; giới hạn của từng ô trùng SettingValidator
 * của api, api vẫn kiểm tra lại.
 */
export function SettingsScreen() {
  const t = useTranslations('moovAdmin.settings');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const settings = useQuery({ queryKey: SETTINGS_KEY, queryFn: () => api.get<Setting[]>('/api/moov-admin/settings') });

  const byKey = new Map((settings.data ?? []).map((s) => [s.key ?? '', s]));
  const value = (key: string) => byKey.get(key)?.value;
  const updatedAt = (...keys: string[]) =>
    keys
      .map((k) => byKey.get(k)?.updatedAt)
      .filter((d): d is string => Boolean(d))
      .sort()
      .at(-1);

  const codeCost = asObject(value('code.credit_cost'));
  const minTopup = asObject(value('min_topup'));
  const quotaBytes = asInt(value('storage.quota_bytes'));

  return (
    <>
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
      <p className="mt-1 max-w-[640px] text-sm text-muted">{t('subtitle')}</p>
      <div className="mt-8 flex max-w-[1040px] flex-col gap-8">
        {settings.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : settings.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(settings.error)}</Notice>
            <Button onClick={() => settings.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : (
          <>
            <SettingsRow title={t('codeCost.title')} hint={t('codeCost.hint')}>
              <SettingForm
                updatedAt={updatedAt('code.credit_cost')}
                save={(form) => [
                  [
                    'code.credit_cost',
                    Object.fromEntries(
                      (['OWN', 'LIBRARY'] as const).map((source) => [source, Object.fromEntries(['3', '6', '12'].map((m) => [m, int(form, `${source}-${m}`)]))]),
                    ),
                  ],
                ]}
              >
                <div className="grid gap-4">
                  {(['OWN', 'LIBRARY'] as const).map((source) => (
                    <fieldset key={source} className="grid grid-cols-3 gap-3">
                      <legend className="col-span-3 mb-2 text-sm font-medium">{t(`codeCost.${source}`)}</legend>
                      {['3', '6', '12'].map((months) => (
                        <TextField
                          key={months}
                          label={t('codeCost.months', { months })}
                          name={`${source}-${months}`}
                          type="number"
                          inputMode="numeric"
                          min={0}
                          max={1000}
                          step={1}
                          required
                          defaultValue={asInt(asObject(codeCost[source])[months])}
                          className="num"
                        />
                      ))}
                    </fieldset>
                  ))}
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('maxPerBatch.title')} hint={t('maxPerBatch.hint')}>
              <SettingForm updatedAt={updatedAt('code.max_per_batch')} save={(form) => [['code.max_per_batch', int(form, 'maxPerBatch')]]}>
                <TextField label={t('maxPerBatch.label')} name="maxPerBatch" type="number" inputMode="numeric" min={1} max={10000} step={1} required defaultValue={asInt(value('code.max_per_batch'))} className="num max-w-[200px]" />
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('device.title')} hint={t('device.hint')}>
              <SettingForm
                updatedAt={updatedAt('device.max_active', 'device.self_remove_per_year')}
                save={(form) => [
                  ['device.max_active', int(form, 'maxActive')],
                  ['device.self_remove_per_year', int(form, 'selfRemove')],
                ]}
              >
                <div className="grid gap-4 sm:grid-cols-2">
                  <TextField label={t('device.maxActive')} name="maxActive" type="number" inputMode="numeric" min={1} max={10} step={1} required defaultValue={asInt(value('device.max_active'))} className="num" />
                  <TextField label={t('device.selfRemove')} name="selfRemove" type="number" inputMode="numeric" min={0} max={100} step={1} required defaultValue={asInt(value('device.self_remove_per_year'))} className="num" />
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('quota.title')} hint={t('quota.hint')}>
              <SettingForm
                updatedAt={updatedAt('storage.quota_bytes')}
                save={(form) => [['storage.quota_bytes', Math.round(Number(form.get('quotaGb')) * GB)]]}
              >
                <TextField
                  label={t('quota.label')}
                  name="quotaGb"
                  type="number"
                  inputMode="decimal"
                  min={0}
                  max={1024}
                  step={0.1}
                  required
                  defaultValue={quotaBytes === undefined ? undefined : Math.round((quotaBytes / GB) * 10) / 10}
                  className="num max-w-[200px]"
                />
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('aiStudio.title')} hint={t('aiStudio.hint')}>
              <SettingForm
                updatedAt={updatedAt('ai.enabled', 'ai.studio_max_items', 'ai.studio_jobs_per_day')}
                save={(form) => [
                  ['ai.enabled', form.get('aiEnabled') === 'true'],
                  ['ai.studio_max_items', int(form, 'maxItems')],
                  ['ai.studio_jobs_per_day', int(form, 'jobsPerDay')],
                ]}
              >
                <div className="grid gap-4 sm:grid-cols-3">
                  <AiEnabledSelect defaultValue={value('ai.enabled') === true} />
                  <TextField label={t('aiStudio.maxItems')} name="maxItems" type="number" inputMode="numeric" min={1} max={20} step={1} required defaultValue={asInt(value('ai.studio_max_items'))} className="num" />
                  <TextField label={t('aiStudio.jobsPerDay')} name="jobsPerDay" type="number" inputMode="numeric" min={1} max={1000} step={1} required defaultValue={asInt(value('ai.studio_jobs_per_day'))} className="num" />
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('minTopup.title')} hint={t('minTopup.hint')}>
              <SettingForm
                updatedAt={updatedAt('min_topup')}
                save={(form) => [
                  ['min_topup', { period: String(form.get('period')), credits: int(form, 'credits'), grace_days: int(form, 'graceDays') }],
                ]}
              >
                <div className="grid gap-4 sm:grid-cols-3">
                  <PeriodSelect defaultValue={minTopup.period === 'YEAR' ? 'YEAR' : 'MONTH'} />
                  <TextField label={t('minTopup.credits')} name="credits" type="number" inputMode="numeric" min={0} max={10_000_000} step={1} required defaultValue={asInt(minTopup.credits)} className="num" />
                  <TextField label={t('minTopup.graceDays')} name="graceDays" type="number" inputMode="numeric" min={0} max={365} step={1} required defaultValue={asInt(minTopup.grace_days)} className="num" />
                </div>
              </SettingForm>
            </SettingsRow>
          </>
        )}
      </div>
    </>
  );
}

/** Công tắc chung của mọi tính năng AI (sinh bài, gợi ý, chấm phát âm). Tắt là ẩn mọi nút AI, kể cả khi api vẫn cấu hình. */
function AiEnabledSelect({ defaultValue }: { defaultValue: boolean }) {
  const t = useTranslations('moovAdmin.settings.aiStudio');
  const id = useId();
  return (
    <div>
      <label htmlFor={id} className="mb-2 block text-sm font-medium">
        {t('enabled')}
      </label>
      <select id={id} name="aiEnabled" defaultValue={defaultValue ? 'true' : 'false'} className="h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base sm:text-sm">
        <option value="true">{t('on')}</option>
        <option value="false">{t('off')}</option>
      </select>
    </div>
  );
}

function PeriodSelect({ defaultValue }: { defaultValue: 'MONTH' | 'YEAR' }) {
  const t = useTranslations('moovAdmin.settings.minTopup');
  const id = useId();
  return (
    <div>
      <label htmlFor={id} className="mb-2 block text-sm font-medium">
        {t('period')}
      </label>
      <select id={id} name="period" defaultValue={defaultValue} className="h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base sm:text-sm">
        <option value="MONTH">{t('MONTH')}</option>
        <option value="YEAR">{t('YEAR')}</option>
      </select>
    </div>
  );
}

/**
 * Một panel cài đặt: các ô nhập, rồi một nút Lưu ở góc dưới phải. `save` đổi nội dung form thành các cặp (key, giá trị
 * mới); mỗi cặp là một lần PUT, api ghi nhật ký từng lần.
 */
function SettingForm({ updatedAt, save, children }: { updatedAt?: string; save: (form: FormData) => Array<[string, unknown]>; children: ReactNode }) {
  const t = useTranslations('moovAdmin.settings');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const mutation = useMutation({
    mutationFn: (pairs: Array<[string, unknown]>) => Promise.all(pairs.map(([key, value]) => api.put<Setting>(`/api/moov-admin/settings/${key}`, { value }))),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: SETTINGS_KEY }),
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    mutation.mutate(save(new FormData(event.currentTarget)));
  }

  return (
    <form onSubmit={submit} className="flex flex-col gap-4">
      {mutation.isError ? <Notice tone="error">{errorText(mutation.error)}</Notice> : null}
      {children}
      <div className="flex flex-wrap items-center justify-end gap-3">
        {mutation.isSuccess ? (
          <span role="status" className="text-sm text-positive">
            {t('saved')}
          </span>
        ) : updatedAt ? (
          <span className="text-xs text-muted">
            {t('updated', { date: format.dateTime(new Date(updatedAt), { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' }) })}
          </span>
        ) : null}
        {/* Năm panel trên một màn hình: nút Lưu là nút viền, không phải năm nút chính màu đen. */}
        <Button type="submit" variant="secondary" pending={mutation.isPending}>
          {t('save')}
        </Button>
      </div>
    </form>
  );
}
