'use client';

import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { ApiError } from '@/shared/api/http';
import { useDebounced } from '@/shared/useDebounced';
import { FormDialog } from '@/shared/ui/FormDialog';
import { TicketIcon } from '@/shared/ui/icons';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { usePromoChange, type Promo, type PromoArea, type PromoCreate, type PromoUpdate } from '../queries';
import { useCenterTargets, useProductTargets } from '../targets';
import { usePromoSentence, type PromoTerms } from '../terms';
import { TargetPicker, type Target } from './TargetPicker';

const MOOV_SCOPES = ['CENTER_CREDIT', 'STUDENT_AI'] as const;
const TYPES = ['PERCENT', 'AMOUNT'] as const;

/** Ô trống là "không đặt". USD gõ theo đô, gửi theo cent. */
const whole = (text: string) => (text.trim() === '' ? null : Number(text));
const cents = (text: string) => (text.trim() === '' ? null : Math.round(Number(text) * 100));

function toLocalInput(iso: string | null | undefined): string {
  if (!iso) return '';
  const date = new Date(iso);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}
// Năm quá 4 chữ số thì Date không đọc được và toISOString() ném lỗi: ô chặn ở max, phần còn lọt thì báo ở ô.
const MAX_DATE = '9999-12-31T23:59';
const badDate = (value: string) => value !== '' && Number.isNaN(new Date(value).getTime());
const fromLocalInput = (value: string) => (value ? new Date(value).toISOString() : null);

/**
 * Tạo hay sửa mã giảm giá. Sửa chỉ được tên, thời hạn và giới hạn lượt (api từ chối phần còn lại): mức giảm, phạm vi, đối tượng hiện dạng đọc kèm lý do.
 */
export function PromoFormDialog({ area, promo, targetNames, onClose, onSaved }: { area: PromoArea; promo: Promo | null; targetNames: string; onClose: () => void; onSaved: (code: string) => void }) {
  const t = useTranslations('promo.form');
  const ts = useTranslations('promo.scope');
  const errorText = useErrorMessage();
  const change = usePromoChange(area);
  const sentence = usePromoSentence();

  const [initial] = useState(() => ({
    name: promo?.name ?? '',
    startsAt: toLocalInput(promo?.startsAt),
    endsAt: toLocalInput(promo?.endsAt),
    maxUses: promo?.maxUses != null ? String(promo.maxUses) : '',
    // Mã mới: mỗi người mua một lượt (mặc định của api); mã đang sửa: trống là không giới hạn.
    perBuyer: promo ? (promo.maxUsesPerBuyer != null ? String(promo.maxUsesPerBuyer) : '') : '1',
  }));
  const [form, setForm] = useState({
    ...initial,
    scope: (area === 'moov' ? 'CENTER_CREDIT' : 'COURSE') as string,
    code: '',
    type: 'PERCENT' as (typeof TYPES)[number],
    percent: '',
    maxVnd: '',
    maxUsd: '',
    amountVnd: '',
    amountUsd: '',
    minVnd: '',
    minUsd: '',
  });
  const set = (key: keyof typeof form) => (e: { target: { value: string } }) => setForm((f) => ({ ...f, [key]: e.target.value }));
  const [targets, setTargets] = useState<Target[]>([]);
  const [search, setSearch] = useState('');
  const q = useDebounced(search.trim(), 300);
  const picksCenters = !promo && area === 'moov' && form.scope === 'CENTER_CREDIT';
  const picksProducts = !promo && area === 'center';
  const centers = useCenterTargets(q, picksCenters);
  const products = useProductTargets(picksProducts);
  const picker = picksCenters ? centers : products;
  // Chưa có danh sách (đang tải hay lỗi) thì không tạo được: mã áp cho tất cả không sửa lại được.
  const targetsMissing = (picksCenters || picksProducts) && (picker.isPending || picker.isError);
  const invalidDates = badDate(form.startsAt) || badDate(form.endsAt);

  const percent = form.type === 'PERCENT';
  const draft: PromoTerms = promo ?? {
    discountType: form.type,
    percent: whole(form.percent),
    maxDiscountVnd: whole(form.maxVnd),
    maxDiscountUsdCents: cents(form.maxUsd),
    amountVnd: whole(form.amountVnd),
    amountUsdCents: cents(form.amountUsd),
    minOrderVnd: whole(form.minVnd),
    minOrderUsdCents: cents(form.minUsd),
  };
  const preview = sentence(draft);

  const badField = change.error instanceof ApiError ? change.error.details.field : undefined;
  const bad = (field: string) => (badField === field ? t('fieldError') : undefined);

  function submit() {
    if (targetsMissing || invalidDates) return;
    const limits = { maxUses: whole(form.maxUses), maxUsesPerBuyer: whole(form.perBuyer) };
    if (promo) {
      // Chỉ gửi ô đã đổi: ô ngày chỉ tới phút, gửi lại nguyên sẽ làm tròn mốc đang lưu.
      const body: PromoUpdate = {};
      if (form.name !== initial.name) body.name = form.name;
      if (form.startsAt !== initial.startsAt) body.startsAt = fromLocalInput(form.startsAt);
      if (form.endsAt !== initial.endsAt) body.endsAt = fromLocalInput(form.endsAt);
      if (form.maxUses !== initial.maxUses) body.maxUses = limits.maxUses;
      if (form.perBuyer !== initial.perBuyer) body.maxUsesPerBuyer = limits.maxUsesPerBuyer;
      change.mutate({ kind: 'update', id: promo.id ?? '', body }, { onSuccess: () => onSaved(promo.code ?? '') });
      return;
    }
    const body: PromoCreate = {
      scope: form.scope,
      code: form.code.trim().toUpperCase(),
      name: form.name,
      discountType: form.type,
      percent: percent ? whole(form.percent) : null,
      maxDiscountVnd: percent ? whole(form.maxVnd) : null,
      maxDiscountUsdCents: percent ? cents(form.maxUsd) : null,
      amountVnd: percent ? null : whole(form.amountVnd),
      amountUsdCents: percent ? null : cents(form.amountUsd),
      minOrderVnd: whole(form.minVnd),
      minOrderUsdCents: cents(form.minUsd),
      targetIds: picksCenters || picksProducts ? targets.map((x) => x.id) : [],
      startsAt: fromLocalInput(form.startsAt),
      endsAt: fromLocalInput(form.endsAt),
      active: true,
      ...limits,
    };
    change.mutate({ kind: 'create', body }, { onSuccess: () => onSaved(body.code ?? '') });
  }

  const vnd = (key: 'maxVnd' | 'amountVnd' | 'minVnd', label: string, field: string) => (
    <TextField label={label} type="number" inputMode="numeric" min={1} step={1} value={form[key]} onChange={set(key)} error={bad(field)} />
  );
  const usd = (key: 'maxUsd' | 'amountUsd' | 'minUsd', label: string, field: string) => (
    <TextField label={label} type="number" inputMode="decimal" min={0.01} step={0.01} value={form[key]} onChange={set(key)} error={bad(field)} />
  );

  return (
    <FormDialog
      wide
      title={promo ? t('editTitle') : t('createTitle')}
      icon={<TicketIcon />}
      submitLabel={promo ? t('save') : t('create')}
      cancelLabel={t('cancel')}
      pending={change.isPending}
      submitDisabled={targetsMissing}
      error={change.isError ? errorText(change.error) : null}
      onSubmit={submit}
      onCancel={onClose}
    >
      {promo ? (
        <div className="rounded-[var(--radius-control)] bg-raised px-4 py-3 text-sm">
          <p className="num font-mono text-base font-bold break-all">{promo.code}</p>
          <p className="mt-1">{ts(promo.scope as 'COURSE')} · {targetNames}</p>
          <p className="mt-2 text-xs text-muted">{t('locked')}</p>
        </div>
      ) : (
        <>
          {area === 'moov' ? (
            <Choice legend={t('scope')} name="scope" value={form.scope} options={MOOV_SCOPES.map((v) => [v as string, ts(v)] as const)} onChange={(scope) => { setForm((f) => ({ ...f, scope })); setTargets([]); }} />
          ) : null}
          <div className="grid gap-4 sm:grid-cols-2">
            <TextField
              autoFocus
              required
              label={t('code')}
              hint={t('codeHint')}
              value={form.code}
              onChange={set('code')}
              pattern="[A-Za-z0-9\-]{4,24}"
              maxLength={24}
              autoComplete="off"
              autoCapitalize="characters"
              spellCheck={false}
              error={bad('code')}
            />
            <TextField label={t('name')} hint={t('nameHint')} value={form.name} onChange={set('name')} maxLength={120} error={bad('name')} />
          </div>
          <Choice legend={t('discountType')} name="discountType" value={form.type} options={TYPES.map((v) => [v, t(`types.${v}`)])} onChange={(type) => setForm((f) => ({ ...f, type }))} />
          <div className="grid gap-4 sm:grid-cols-2">
            {percent ? (
              <>
                <TextField className="sm:col-span-2" required label={t('percent')} type="number" inputMode="numeric" min={1} max={99} step={1} value={form.percent} onChange={set('percent')} error={bad('percent')} />
                {vnd('maxVnd', t('maxVnd'), 'maxDiscountVnd')}
                {usd('maxUsd', t('maxUsd'), 'maxDiscountUsdCents')}
                <p className="-mt-2 text-xs text-muted sm:col-span-2">{t('maxHint')}</p>
              </>
            ) : (
              <>
                {vnd('amountVnd', t('amountVnd'), 'amountVnd')}
                {usd('amountUsd', t('amountUsd'), 'amountUsdCents')}
                <p className="-mt-2 text-xs text-muted sm:col-span-2">{t('amountHint')}</p>
              </>
            )}
            {vnd('minVnd', t('minVnd'), 'minOrderVnd')}
            {usd('minUsd', t('minUsd'), 'minOrderUsdCents')}
            <p className="-mt-2 text-xs text-muted sm:col-span-2">{t('minHint')}</p>
          </div>
          {picksCenters || picksProducts ? (
            <TargetPicker
              legend={picksCenters ? t('targetsCenters') : t('targetsProducts')}
              options={picker.data ?? []}
              selected={targets}
              onChange={setTargets}
              loading={picker.isPending}
              error={picker.isError ? picker.error : null}
              retrying={picker.isFetching}
              onRetry={() => void picker.refetch()}
              {...(picksCenters ? { searchLabel: t('searchCenters'), search, onSearch: setSearch } : {})}
            />
          ) : null}
        </>
      )}

      <div className="grid gap-4 sm:grid-cols-2">
        {promo ? <TextField className="sm:col-span-2" autoFocus label={t('name')} hint={t('nameHint')} value={form.name} onChange={set('name')} maxLength={120} error={bad('name')} /> : null}
        <TextField label={t('startsAt')} type="datetime-local" max={MAX_DATE} value={form.startsAt} onChange={set('startsAt')} error={badDate(form.startsAt) ? t('dateError') : undefined} />
        <TextField label={t('endsAt')} type="datetime-local" max={MAX_DATE} value={form.endsAt} onChange={set('endsAt')} error={badDate(form.endsAt) ? t('dateError') : bad('endsAt')} />
        <TextField label={t('maxUses')} hint={t('blankUnlimited')} type="number" inputMode="numeric" min={1} step={1} value={form.maxUses} onChange={set('maxUses')} error={bad('maxUses')} />
        <TextField label={t('perBuyer')} hint={t('blankUnlimited')} type="number" inputMode="numeric" min={1} step={1} value={form.perBuyer} onChange={set('perBuyer')} error={bad('maxUsesPerBuyer')} />
      </div>

      <div aria-live="polite" className="rounded-[var(--radius-control)] border border-dashed border-control px-4 py-3">
        <p className="text-xs text-muted">{t('preview')}</p>
        <p className={`num mt-1 text-[15px] ${preview ? 'font-semibold' : 'text-muted'}`}>{preview ?? t('previewEmpty')}</p>
      </div>
    </FormDialog>
  );
}

function Choice<V extends string>({ legend, name, value, options, onChange }: { legend: string; name: string; value: V; options: (readonly [V, string])[]; onChange: (value: V) => void }) {
  return (
    <fieldset>
      <legend className="mb-2 text-sm font-medium">{legend}</legend>
      <div className="flex flex-wrap gap-2">
        {options.map(([option, label]) => (
          <label
            key={option}
            className={`flex min-h-11 cursor-pointer items-center gap-2 rounded-[var(--radius-control)] border px-4 text-sm ${value === option ? 'border-accent bg-accent-soft font-medium text-accent-ink' : 'border-control bg-surface'}`}
          >
            <input type="radio" name={name} value={option} checked={value === option} onChange={() => onChange(option)} className="size-4 accent-[var(--primary)]" />
            {label}
          </label>
        ))}
      </div>
    </fieldset>
  );
}
