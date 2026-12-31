'use client';

import { useFormatter, useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useId, useRef, useState, type Dispatch, type SetStateAction } from 'react';
import { LANGUAGES, locales, type Locale } from '@/i18n/config';
import { Button, SECONDARY_BUTTON } from '@/shared/ui/Button';
import { availabilityText } from '@/shared/ui/CountryAvailability';
import { ApiError } from '@/shared/api/http';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { FormDialog } from '@/shared/ui/FormDialog';
import { LoadError } from '@/shared/ui/LoadError';
import { PlusIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useSaveProduct, useSellableCourses, useShopProducts, useTranslateProductTexts, type ShopProduct, type ShopProductInput } from './queries';
import { ShopFrame } from './ShopTabs';
import { useAiStatus } from '../studio/ai/aiGenerate';
import { CourseCountriesDialog } from '../studio/CourseCountries';

const MONTHS = [1, 3, 6, 9, 12] as const;
const SELECT = 'block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base focus-visible:outline-3 focus-visible:outline-offset-2';

/**
 * Sản phẩm của cửa hàng khoá (Figma V6-05): khoá lẻ (một khoá) hoặc Combo (từ hai khoá), một giá và một thời hạn. Phụ huynh chỉ thấy sản phẩm "Đang bán". Giá niêm yết
 * chỉ để gạch ngang bên cạnh giá bán; giá PayPal tính bằng xu USD, bỏ trống thì không bán qua PayPal.
 */
export function ProductsScreen() {
  const t = useTranslations('centerAdmin.shop.products');
  const format = useFormatter();
  const products = useShopProducts();
  const tAvailability = useTranslations('common.availability');
  const locale = useLocale();
  const courses = useSellableCourses();
  // Khoá đang đổi nước bán (gói một khoá đổi ngay ở đây; Combo đổi ở từng khoá trong Studio).
  const [countriesOf, setCountriesOf] = useState<string | null>(null);
  const [editing, setEditing] = useState<ShopProduct | 'new' | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const money = (vnd: number) => format.number(vnd, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 });
  const rows = products.data ?? [];
  // Chỉ khoá của chính trung tâm đổi được nước: khoá kho Moov bán ở mọi nước và không mở được ở Studio.
  const own = new Set((courses.data?.items ?? []).map((c) => c.id));

  return (
    <ShopFrame>
      <div className="flex flex-col gap-4">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <p className="max-w-[640px] text-sm text-muted">{t('subtitle')}</p>
          <Button variant="primary" onClick={() => { setNotice(null); setEditing('new'); }}>
            <PlusIcon />
            {t('new')}
          </Button>
        </div>
        {notice ? <Notice tone="success">{notice}</Notice> : null}
        {products.isPending ? (
          <p role="status" className="text-sm text-muted">…</p>
        ) : products.isError ? (
          <LoadError error={products.error} onRetry={() => products.refetch()} />
        ) : rows.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-6 text-sm text-muted">{t('empty')}</p>
        ) : (
          <ul className="flex flex-col gap-3">
            {rows.map((p) => (
              <li key={p.id} className="flex flex-wrap items-center gap-x-6 gap-y-3 rounded-[var(--radius-card)] border border-control bg-surface px-4 py-3">
                <div className="min-w-0 flex-1 basis-64">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-semibold">{p.name}</span>
                    <StatusPill tone="accent">{t(`kind.${(p.kind ?? 'SINGLE') as 'SINGLE'}`)}</StatusPill>
                    <StatusPill tone={p.active ? 'positive' : 'neutral'}>{p.active ? t('active') : t('hidden')}</StatusPill>
                  </div>
                  <p className="mt-1 text-sm text-muted">{(p.courses ?? []).map((c) => c.title).join(', ')} · {t('duration', { months: p.durationMonths ?? 0 })}</p>
                  {p.countries && p.countries.length === 0 ? (
                    <p className="mt-1 text-sm font-medium text-negative">{t('noCountry')}</p>
                  ) : (
                    <p className="mt-1 text-sm text-muted">
                      {t('countries', { countries: availabilityText({ all: !p.countries, countries: p.countries ?? [] }, locale, tAvailability('all')) })}
                    </p>
                  )}
                  <NoCategoryNote courseIds={(p.courses ?? []).map((c) => c.id!)} courses={courses.data?.items ?? []} />
                </div>
                <div className="num text-right">
                  <div className="text-base font-semibold">{p.kind === 'TRIAL' ? t('kind.TRIAL') : money(p.priceVnd ?? 0)}</div>
                  {(p.listPriceVnd ?? 0) > (p.priceVnd ?? 0) ? <s className="text-xs text-muted">{money(p.listPriceVnd ?? 0)}</s> : null}
                </div>
                <div className="flex flex-wrap justify-end gap-2">
                  {(p.courses ?? []).length === 1 ? (
                    own.has(p.courses![0].id) ? <Button onClick={() => { setNotice(null); setCountriesOf(p.courses![0].id!); }}>{t('changeCountries')}</Button> : null
                  ) : (
                    (p.courses ?? []).filter((c) => own.has(c.id)).map((c) => (
                      <Link key={c.id} href={`/admin/courses/${c.id}`} className={`inline-flex min-h-10 items-center rounded-[var(--radius-control)] px-3 text-sm font-medium ${SECONDARY_BUTTON}`}>
                        {t('courseCountries', { title: c.title ?? '' })}
                      </Link>
                    ))
                  )}
                  <Button onClick={() => { setNotice(null); setEditing(p); }}>{t('edit')}</Button>
                </div>
              </li>
            ))}
          </ul>
        )}
      </div>
      {countriesOf ? (
        <CourseCountriesDialog
          courseId={countriesOf}
          submitLabel={t('form.save')}
          onSaved={() => {
            setCountriesOf(null);
            setNotice(t('saved'));
          }}
          onCancel={() => setCountriesOf(null)}
        />
      ) : null}
      {editing ? (
        <ProductDialog
          product={editing === 'new' ? null : editing}
          onClose={() => setEditing(null)}
          onSaved={() => {
            setEditing(null);
            setNotice(t('saved'));
          }}
        />
      ) : null}
    </ShopFrame>
  );
}

/** Khoá môn "Tổng hợp" không thuộc phân hệ nào của trang tìm khoá: nhắc người bán chọn môn. */
function NoCategoryNote({ courseIds, courses }: { courseIds: string[]; courses: { id?: string; title?: string; subject?: string }[] }) {
  const t = useTranslations('centerAdmin.shop.products');
  const titles = courses.filter((c) => courseIds.includes(c.id!) && c.subject === 'GENERAL').map((c) => c.title);
  return titles.length === 0 ? null : <p className="mt-1 text-sm font-medium text-ink">{t('noCategory', { titles: titles.join(', ') })}</p>;
}

function ProductDialog({ product, onClose, onSaved }: { product: ShopProduct | null; onClose: () => void; onSaved: () => void }) {
  const t = useTranslations('centerAdmin.shop.products.form');
  const tKind = useTranslations('centerAdmin.shop.products.kind');
  const id = useId();
  const courses = useSellableCourses();
  const save = useSaveProduct();
  const [kind, setKind] = useState<'SINGLE' | 'COMBO' | 'TRIAL'>(product?.kind === 'COMBO' ? 'COMBO' : product?.kind === 'TRIAL' ? 'TRIAL' : 'SINGLE');
  const [picked, setPicked] = useState<string[]>((product?.courses ?? []).map((c) => c.id!).filter(Boolean));
  const options = courses.data?.items ?? [];
  const [languages, setLanguages] = useState<Languages>({ texts: product?.texts ?? {}, result: null });
  const translation = useTranslateProductTexts();

  const toggle = (courseId: string) =>
    setPicked((current) => (kind !== 'COMBO' ? [courseId] : current.includes(courseId) ? current.filter((c) => c !== courseId) : [...current, courseId]));
  const number = (data: FormData, key: string): number | undefined => {
    const raw = String(data.get(key) ?? '').trim();
    return raw === '' ? undefined : Number(raw);
  };

  return (
    <FormDialog
      title={product ? t('editTitle') : t('createTitle')}
      submitLabel={t('save')}
      cancelLabel={t('cancel')}
      // Đang dịch thì chưa cho lưu hay đóng: bản dịch về sau khi hộp đóng là mất, mà lượt AI vẫn bị tính.
      pending={save.isPending || translation.isPending}
      submitDisabled={picked.length === 0}
      error={save.error}
      onCancel={onClose}
      onSubmit={(data) => {
        const body: ShopProductInput = {
          sku: product?.sku ?? String(data.get('sku') ?? '').trim(),
          kind,
          name: String(data.get('name') ?? '').trim(),
          description: String(data.get('description') ?? '').trim() || undefined,
          durationMonths: number(data, 'months'),
          priceVnd: kind === 'TRIAL' ? 0 : number(data, 'price'),
          listPriceVnd: kind === 'TRIAL' ? undefined : number(data, 'listPrice'),
          priceUsdCents: kind === 'TRIAL' ? undefined : number(data, 'usd'),
          active: data.get('active') === 'on',
          sortOrder: number(data, 'sort') ?? 0,
          courseIds: kind === 'COMBO' ? picked : picked.slice(0, 1),
          // Luôn gửi cả bộ: api thay toàn bộ và bỏ ô trống, nên gỡ một ngôn ngữ ở đây là xoá nó.
          texts: languages.texts,
        };
        save.mutate({ id: product?.id, body }, { onSuccess: onSaved });
      }}
    >
      <div className="flex flex-col gap-4">
        <TextField label={t('sku')} hint={t('skuHint')} name="sku" defaultValue={product?.sku ?? ''} readOnly={!!product} required maxLength={40} autoFocus={!product} />
        <TextField label={t('name')} name="name" defaultValue={product?.name ?? ''} required maxLength={80} autoFocus={!!product} />
        <TextField label={t('description')} name="description" defaultValue={product?.description ?? ''} maxLength={300} />
        <OtherLanguages value={languages} onChange={setLanguages} translation={translation} />
        <div>
          <label htmlFor={`${id}-kind`} className="mb-2 block text-sm font-medium">{t('kind')}</label>
          <select
            id={`${id}-kind`}
            value={kind}
            onChange={(e) => {
              const next = e.target.value === 'COMBO' ? 'COMBO' : e.target.value === 'TRIAL' ? 'TRIAL' : 'SINGLE';
              setKind(next);
              if (next !== 'COMBO') setPicked((c) => c.slice(0, 1));
            }}
            className={SELECT}
          >
            <option value="SINGLE">{tKind('SINGLE')}</option>
            <option value="COMBO">{tKind('COMBO')}</option>
            <option value="TRIAL">{tKind('TRIAL')}</option>
          </select>
          {kind === 'TRIAL' ? <p className="mt-1.5 text-xs text-muted">{t('trialHint')}</p> : null}
        </div>
        <fieldset>
          <legend className="mb-1 text-sm font-medium">{t('courses')}</legend>
          <p className="mb-2 text-xs text-muted">{t('coursesHint')}</p>
          {courses.isPending ? (
            <p role="status" className="text-sm text-muted">…</p>
          ) : options.length === 0 ? (
            <p className="text-sm text-muted">{t('noCourses')}</p>
          ) : (
            <div className="flex max-h-48 flex-col gap-1 overflow-y-auto">
              {options.map((c) => (
                <label key={c.id} className="flex min-h-10 cursor-pointer items-center gap-3 rounded-md px-2 hover:bg-raised">
                  <input
                    type={kind !== 'COMBO' ? 'radio' : 'checkbox'}
                    name={`${id}-course`}
                    checked={picked.includes(c.id!)}
                    onChange={() => toggle(c.id!)}
                    className="size-4 flex-none"
                  />
                  <span className="text-sm">{c.title}</span>
                </label>
              ))}
            </div>
          )}
          <NoCategoryNote courseIds={picked} courses={options} />
        </fieldset>
        <div className="grid gap-4 sm:grid-cols-2">
          <div>
            <label htmlFor={`${id}-months`} className="mb-2 block text-sm font-medium">{t('months')}</label>
            <select id={`${id}-months`} name="months" defaultValue={product?.durationMonths ?? 6} className={SELECT}>
              {MONTHS.map((m) => (
                <option key={m} value={m}>{m}</option>
              ))}
            </select>
          </div>
          <TextField label={t('sort')} name="sort" type="number" inputMode="numeric" defaultValue={product?.sortOrder ?? 0} />
          {kind !== 'TRIAL' ? (
            <>
              <TextField label={t('price')} name="price" type="number" inputMode="numeric" min={5000} step={1000} defaultValue={product?.priceVnd || ''} required />
              <TextField label={t('listPrice')} name="listPrice" type="number" inputMode="numeric" min={0} step={1000} defaultValue={product?.listPriceVnd ?? ''} />
            </>
          ) : null}
        </div>
        {kind !== 'TRIAL' ? <TextField label={t('usd')} hint={t('usdHint')} name="usd" type="number" inputMode="numeric" min={0} defaultValue={product?.priceUsdCents ?? ''} /> : null}
        <label className="flex min-h-10 cursor-pointer items-center gap-3 text-sm font-medium">
          <input type="checkbox" name="active" defaultChecked={product?.active ?? true} className="size-4" />
          {t('active')}
        </label>
      </div>
    </FormDialog>
  );
}

type ProductTexts = NonNullable<ShopProductInput['texts']>;

/** `result`: kết quả lần bấm dịch gần nhất. `failed`: các tiếng AI lỗi. `empty`: AI không đưa ra bản dịch nào (api đã trả lại lượt). */
type Languages = { texts: ProductTexts; result: { filled: number; failed: Locale[]; empty: boolean } | null };

/** Chỉ điền ô đang trống: chữ chủ trung tâm đã gõ (kể cả gõ trong lúc chờ) không bao giờ bị ghi đè. */
function fillEmpty(texts: ProductTexts, incoming: ProductTexts, failed: Locale[]): Languages {
  const next = { ...texts };
  let filled = 0;
  for (const [code, text] of Object.entries(incoming)) {
    const current = next[code];
    const name = !current?.name?.trim() && text.name ? text.name : current?.name;
    const description = !current?.description?.trim() && text.description ? text.description : current?.description;
    if (name !== current?.name || description !== current?.description) {
      next[code] = { name, description };
      filled += 1;
    }
  }
  return { texts: next, result: { filled, failed, empty: Object.keys(incoming).length === 0 } };
}

/**
 * Tên và mô tả gói ở ngôn ngữ khác (V194), trung tâm tự nhập hay bấm dịch bằng AI rồi xem lại. Gấp sẵn vì phần lớn gói không cần. Ô trống thì phụ huynh thấy bản tiếng Anh hay chữ gốc,
 * nên không ô nào bắt buộc. Trần độ dài theo api, rộng hơn ô gốc: bản dịch thường dài hơn.
 */
function OtherLanguages({ value, onChange, translation }: {
  value: Languages;
  onChange: Dispatch<SetStateAction<Languages>>;
  translation: ReturnType<typeof useTranslateProductTexts>;
}) {
  const format = useFormatter();
  const t = useTranslations('centerAdmin.shop.products.form');
  const { texts, result } = value;
  const setTexts = (next: ProductTexts) => onChange((current) => ({ ...current, texts: next }));
  const ai = useAiStatus();
  const [nameMissing, setNameMissing] = useState(false);
  const id = useId();
  const summary = useRef<HTMLElement>(null);
  const [choice, setChoice] = useState<Locale | ''>('');
  // Ngôn ngữ vừa thêm nhận focus, để người dùng bàn phím gõ tiếp ngay.
  const [added, setAdded] = useState<Locale | null>(null);
  const shown = locales.filter((code) => texts[code]);
  const rest = locales.filter((code) => !texts[code]);

  // Ô tên và mô tả gốc không điều khiển bằng state: đọc thẳng từ form lúc bấm.
  const translate = (form: HTMLFormElement) => {
    const nameInput = form.elements.namedItem('name') as HTMLInputElement;
    const name = nameInput.value.trim();
    const description = (form.elements.namedItem('description') as HTMLInputElement).value.trim();
    setNameMissing(!name);
    // Chỉ hỏi các tiếng còn ô trống; đủ chữ cả rồi thì không gọi, để không mất lượt.
    const missing = locales.filter((code) => !texts[code]?.name?.trim() || (!!description && !texts[code]?.description?.trim()));
    onChange((current) => ({ ...current, result: name && missing.length === 0 ? { filled: 0, failed: [], empty: false } : null }));
    if (!name) {
      translation.reset();
      nameInput.focus();
      return;
    }
    if (missing.length === 0) {
      translation.reset();
      return;
    }
    translation.mutate(
      { name, description: description || undefined, languages: missing },
      { onSuccess: (data) => onChange((current) => fillEmpty(current.texts, data.texts ?? {}, locales.filter((code) => data.failed?.includes(code)))) },
    );
  };

  const add = () => {
    if (!choice) return;
    setTexts({ ...texts, [choice]: {} });
    setAdded(choice);
    setChoice('');
  };
  const remove = (code: Locale) => {
    const next = { ...texts };
    delete next[code];
    setTexts(next);
    // Nút vừa bấm biến mất: đưa focus về đầu phần này thay vì rơi ra ngoài hộp thoại.
    summary.current?.focus();
  };

  return (
    <details className="rounded-[var(--radius-control)] border border-control px-4 py-3">
      <summary ref={summary} className="cursor-pointer text-sm font-medium focus-visible:outline-3 focus-visible:outline-offset-2">
        {t('languages', { count: shown.length })}
      </summary>
      <p className="mt-2 text-xs text-muted">{t('languagesHint')}</p>
      {ai.data?.available ? (
        <div className="mt-3 flex flex-col items-start gap-2">
          <Button pending={translation.isPending} onClick={(e) => e.currentTarget.form && translate(e.currentTarget.form)}>
            {translation.isPending ? t('translating') : t('translate')}
          </Button>
          <p className="text-xs text-muted">{t('translateCost')}</p>
          <p aria-live="polite" className="text-sm font-medium empty:hidden">
            {translation.isPending ? (
              <span className="sr-only">{t('translating')}</span>
            ) : nameMissing ? (
              t('translateNameFirst')
            ) : result ? (
              <>
                {result.filled > 0 ? t('translateDone', { count: result.filled }) : result.failed.length > 0 ? null : result.empty ? t('translateEmpty') : t('translateNothing')}
                {result.failed.length > 0 ? ` ${t('translateMissing', { languages: format.list(result.failed.map((code) => LANGUAGES[code].name)) })}` : null}
              </>
            ) : null}
          </p>
          {translation.error ? (
            <ErrorNotice error={translation.error} message={translation.error instanceof ApiError && translation.error.code === 'AI_FAILED' ? t('translateFailed') : undefined} />
          ) : null}
        </div>
      ) : null}
      {shown.map((code) => (
        <fieldset key={code} className="mt-3 flex min-w-0 flex-col gap-3 border-t border-control pt-3">
          <legend className="sr-only">{LANGUAGES[code].name}</legend>
          <div className="flex items-center justify-between gap-3">
            <span aria-hidden="true" lang={code} className="text-sm font-semibold">{LANGUAGES[code].name}</span>
            <Button variant="ghost" aria-label={t('removeLanguage', { language: LANGUAGES[code].name })} onClick={() => remove(code)}>{t('remove')}</Button>
          </div>
          <TextField label={t('name')} lang={code} value={texts[code]?.name ?? ''} maxLength={120} autoFocus={added === code}
            onChange={(e) => setTexts({ ...texts, [code]: { ...texts[code], name: e.target.value } })} />
          <TextField label={t('description')} lang={code} value={texts[code]?.description ?? ''} maxLength={500}
            onChange={(e) => setTexts({ ...texts, [code]: { ...texts[code], description: e.target.value } })} />
        </fieldset>
      ))}
      {rest.length > 0 ? (
        <div className="mt-3 flex flex-wrap items-end gap-2">
          <div className="min-w-0 flex-1 basis-40">
            <label htmlFor={`${id}-language`} className="mb-2 block text-sm font-medium">{t('language')}</label>
            <select id={`${id}-language`} value={choice} onChange={(e) => setChoice(e.target.value as Locale | '')} className={SELECT}>
              <option value="">{t('chooseLanguage')}</option>
              {rest.map((code) => (
                <option key={code} value={code} lang={code}>{LANGUAGES[code].name}</option>
              ))}
            </select>
          </div>
          <Button disabled={!choice} onClick={add}>{t('addLanguage')}</Button>
        </div>
      ) : null}
    </details>
  );
}
