'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useRouter } from 'next/navigation';
import { useId, useState, type ChangeEvent, type CSSProperties, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { CountrySelect } from '@/shared/ui/CountrySelect';
import { appInitial, shortAppName } from '@/shared/appName';
import { Notice } from '@/shared/ui/Notice';
import { SaveIcon, UploadIcon } from '@/shared/ui/icons';
import { useOrigin } from '@/shared/useOrigin';
import { planetImage, WORLDS } from '@/shared/worlds';
import { SettingsRow } from '@/shared/ui/SettingsRow';
import { LeaderboardSetting } from './LeaderboardSetting';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useAdminSession } from './AdminContext';

type Branding = components['schemas']['BrandingResponse'];

const BRANDING_KEY = ['admin', 'branding'] as const;
const HEX = /^#[0-9a-fA-F]{6}$/;
/** Màu mặc định của app khi trung tâm chưa chọn: xanh MoovPark (globals.css). */
const DEFAULT_COLOR = '#074694';
/** Giới hạn của api (LogoProcessor): kiểm tra trước để không tải 2 MB lên chỉ để bị từ chối. */
const MAX_LOGO_BYTES = 2 * 1024 * 1024;
/** Màu gợi ý (Figma V5-14): màu Moov, cam, xanh lá, đỏ, tím, xanh da trời, gần đen. Gõ mã khác vẫn được. */
const SWATCHES = ['#074694', '#F5A524', '#1FA055', '#E84A4A', '#7B61FF', '#0EA5E9', '#111827'] as const;
const FORM_ID = 'branding-form';

/** Tên app, màu chính và logo (chỉ chủ trung tâm). Câu hỏi của màn hình: app của trung tâm trông thế nào với học sinh. */
export function BrandingScreen() {
  const t = useTranslations('centerAdmin.branding');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const branding = useQuery({ queryKey: BRANDING_KEY, queryFn: () => api.get<Branding>('/api/admin/branding') });

  // Đang tải hay lỗi vẫn có tiêu đề trang: người đọc màn hình và bố cục không thấy trang "mất" rồi "hiện".
  if (branding.isPending || branding.isError) {
    return (
      <>
        <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
        <p className="mt-1 max-w-[640px] text-sm text-muted">{t('subtitle')}</p>
        <div className="mt-6">
          {branding.isPending ? (
            <p className="text-sm text-muted">{tCommon('loading')}</p>
          ) : (
            <div className="flex flex-col items-start gap-3">
              <Notice tone="error">{errorText(branding.error)}</Notice>
              <Button onClick={() => branding.refetch()}>{tCommon('retry')}</Button>
            </div>
          )}
        </div>
      </>
    );
  }
  return <BrandingEditor saved={branding.data} title={t('title')} subtitle={t('subtitle')} />;
}

/**
 * Tên và màu đang sửa là state nháp, lấy giá trị đã lưu một lần lúc mở: lưu xong thì nháp đã trùng với giá trị mới. Một nút
 * "Lưu thay đổi" ở đầu trang lưu tên và màu (logo tải lên là thao tác riêng, có hiệu lực ngay).
 */
function BrandingEditor({ saved, title, subtitle }: { saved: Branding; title: string; subtitle: string }) {
  const t = useTranslations('centerAdmin.branding');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const router = useRouter();
  const session = useAdminSession();
  const [appName, setAppName] = useState(saved.appName ?? '');
  const [color, setColor] = useState(saved.primaryColor ?? '');
  const [locale, setLocale] = useState<'vi' | 'en'>(saved.locale === 'en' ? 'en' : 'vi');
  const [country, setCountry] = useState(saved.billingCountry ?? '');
  const previewName = appName.trim() || session.name;
  const previewColor = HEX.test(color) ? color : DEFAULT_COLOR;
  const colorValid = color === '' || HEX.test(color);

  const save = useMutation({
    mutationFn: () =>
      api.put<Branding>('/api/admin/branding', { appName: appName.trim() || null, primaryColor: color === '' ? null : color, locale, billingCountry: country || null }),
    onSuccess: (data) => {
      queryClient.setQueryData(BRANDING_KEY, data);
      // Tên và màu trong sidebar đến từ layout (server): tải lại để thấy ngay.
      router.refresh();
    },
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (colorValid) save.mutate();
  }

  return (
    <>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="min-w-0">
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{title}</h1>
          <p className="mt-1 max-w-[640px] text-sm text-muted">{subtitle}</p>
        </div>
        <div className="flex items-center gap-3">
          {save.isSuccess ? (
            <span role="status" className="text-sm text-positive">
              {t('saved')}
            </span>
          ) : null}
          <Button type="submit" form={FORM_ID} variant="primary" pending={save.isPending} disabled={!colorValid}>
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

      <div className="mt-6 grid gap-6 xl:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
        <div className="flex min-w-0 flex-col gap-4">
          <form id={FORM_ID} onSubmit={submit} className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
            <NameColorFields
              appName={appName}
              color={color}
              onAppName={(value) => {
                save.reset();
                setAppName(value);
              }}
              onColor={(value) => {
                save.reset();
                setColor(value);
              }}
              colorValid={colorValid}
            />
          </form>
          <LanguageCountryCard
            locale={locale}
            country={country}
            onLocale={(value) => {
              save.reset();
              setLocale(value);
            }}
            onCountry={(value) => {
              save.reset();
              setCountry(value);
            }}
          />
          <LogoPanel saved={saved} />
          <AddressCard slug={session.slug} />
        </div>
        <Preview name={previewName} color={previewColor} icons={saved.icons} logoUrl={saved.logoUrl} />
      </div>

      {/* Trung tâm MOOV (kho giáo trình) không có app học sinh. */}
      {session.isMoov ? null : (
        <div className="mt-8 border-t border-border pt-8">
          <SettingsRow title={t('leaderboard.section')} hint={t('leaderboard.sectionHint')}>
            <LeaderboardSetting />
          </SettingsRow>
        </div>
      )}
    </>
  );
}

/**
 * Ngôn ngữ app học sinh (khi em chưa tự chọn) và nước thanh toán (C1). Nước quyết định cổng: Việt Nam VNPAY bằng VND, nước khác PayPal bằng USD;
 * api từ chối đổi khi còn đơn nạp chờ thanh toán (`BILLING_COUNTRY_LOCKED`).
 */
function LanguageCountryCard(props: { locale: 'vi' | 'en'; country: string; onLocale: (v: 'vi' | 'en') => void; onCountry: (v: string) => void }) {
  const t = useTranslations('centerAdmin.branding');
  const legendId = useId();
  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <div className="flex flex-col gap-5">
        <div>
          <p id={legendId} className="mb-2 text-sm font-medium">
            {t('locale')}
          </p>
          <div role="radiogroup" aria-labelledby={legendId} className="inline-flex overflow-hidden rounded-[var(--radius-control)] border border-control">
            {(['vi', 'en'] as const).map((value) => (
              <button
                key={value}
                type="button"
                role="radio"
                aria-checked={props.locale === value}
                onClick={() => props.onLocale(value)}
                className={`h-10 px-5 text-sm font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-accent ${props.locale === value ? 'bg-ink text-surface' : 'bg-surface hover:bg-raised'}`}
              >
                {t(`locale_${value}`)}
              </button>
            ))}
          </div>
          <p className="mt-1.5 text-xs text-muted">{t('localeHint')}</p>
        </div>
        <CountrySelect label={t('country')} value={props.country} onChange={props.onCountry} hint={t('countryHint')} />
      </div>
    </section>
  );
}

function NameColorFields(props: { appName: string; color: string; colorValid: boolean; onAppName: (v: string) => void; onColor: (v: string) => void }) {
  const t = useTranslations('centerAdmin.branding');
  const pickerId = useId();
  const hexColor = HEX.test(props.color) ? props.color : null;
  const label = shortAppName(props.appName);

  return (
    <div className="flex flex-col gap-5">
      <TextField
        label={t('appName')}
        name="appName"
        value={props.appName}
        onChange={(e) => props.onAppName(e.target.value)}
        maxLength={100}
        hint={label ? t('appNameHintNamed', { name: label }) : t('appNameHint')}
      />
      <div>
        <p id={`${pickerId}-label`} className="mb-2 text-sm font-medium">
          {t('color')}
        </p>
        <div className="flex flex-wrap items-center gap-2" role="group" aria-labelledby={`${pickerId}-label`}>
          {SWATCHES.map((swatch) => {
            const selected = props.color.toLowerCase() === swatch.toLowerCase();
            return (
              <button
                key={swatch}
                type="button"
                aria-label={swatch}
                aria-pressed={selected}
                onClick={() => props.onColor(swatch)}
                style={{ background: swatch }}
                className={`size-8 flex-none rounded-[var(--radius-control)] border-2 transition-shadow focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${selected ? 'border-surface shadow-[0_0_0_2px_var(--primary)]' : 'border-transparent'}`}
              />
            );
          })}
          <input
            aria-label={t('colorCode')}
            name="primaryColor"
            value={props.color}
            onChange={(e) => {
              // Dán mã từ công cụ thiết kế thường không có '#': thêm giúp.
              const typed = e.target.value.trim();
              props.onColor(typed === '' || typed.startsWith('#') ? typed : `#${typed}`);
            }}
            placeholder={DEFAULT_COLOR}
            spellCheck={false}
            autoCapitalize="none"
            aria-invalid={props.colorValid ? undefined : true}
            className="ml-1 block h-10 w-28 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track aria-invalid:border-negative"
          />
          {/* Ô màu phẳng; bấm vào mở bảng chọn màu của trình duyệt (input nằm ẩn bên trong nhãn). */}
          <label
            htmlFor={pickerId}
            className="block size-10 flex-none cursor-pointer rounded-[var(--radius-control)] border border-control has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent"
            style={{ background: hexColor ?? DEFAULT_COLOR }}
          >
            <span className="sr-only">{t('colorPicker')}</span>
            <input id={pickerId} type="color" value={hexColor ? hexColor.toLowerCase() : DEFAULT_COLOR} onChange={(e) => props.onColor(e.target.value)} className="sr-only" />
          </label>
        </div>
        {props.colorValid ? (
          <p className="mt-2 text-xs text-muted">{t('colorHint')}</p>
        ) : (
          <p className="mt-2 text-xs text-negative">{t('colorHint')}</p>
        )}
      </div>
    </div>
  );
}

function LogoPanel({ saved }: { saved: Branding }) {
  const t = useTranslations('centerAdmin.branding');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const router = useRouter();
  const inputId = useId();
  const hintId = useId();
  const [tooLarge, setTooLarge] = useState(false);
  const [fileName, setFileName] = useState<string | null>(null);

  const upload = useMutation({
    mutationFn: (file: File) => {
      const form = new FormData();
      form.append('file', file);
      return api.putForm<Branding>('/api/admin/branding/logo', form);
    },
    onSuccess: (data, file) => {
      // Tên file chỉ hiện khi file đó đã thành logo: tải lỗi thì không ghép tên file bị từ chối với logo cũ.
      setFileName(file.name);
      queryClient.setQueryData(BRANDING_KEY, data);
      router.refresh();
    },
  });

  function choose(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    setTooLarge(file.size > MAX_LOGO_BYTES);
    if (file.size <= MAX_LOGO_BYTES) upload.mutate(file);
  }

  const logoUrl = saved.logoUrl;
  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5" aria-labelledby={`${inputId}-title`}>
      <h2 id={`${inputId}-title`} className="mb-3 text-sm font-medium">
        {t('logoSection')}
      </h2>
      {upload.isError ? <div className="mb-3"><Notice tone="error">{errorText(upload.error)}</Notice></div> : null}
      {tooLarge ? <div className="mb-3"><Notice tone="error">{t('logoHint')}</Notice></div> : null}
      {upload.isSuccess ? <div className="mb-3"><Notice tone="success">{t('uploaded')}</Notice></div> : null}

      <div className="flex flex-wrap items-center gap-4 rounded-[var(--radius-card)] border border-dashed border-control p-4">
        {logoUrl ? (
          // eslint-disable-next-line @next/next/no-img-element -- ảnh ở bucket công khai, không qua image optimizer (AGENTS.md)
          <img src={logoUrl} alt="" width={72} height={72} className="size-[72px] flex-none rounded-[var(--radius-card)] border border-border object-contain p-1" />
        ) : null}
        <div className="flex min-w-0 flex-1 flex-col items-start gap-2">
          {logoUrl ? (
            fileName ? <p className="max-w-full truncate text-sm font-medium">{fileName}</p> : null
          ) : (
            <p className="text-sm text-muted">{t('noLogo')}</p>
          )}
          <p id={hintId} className="text-xs text-muted">
            {t('logoHint')}
          </p>
          <label
            htmlFor={inputId}
            aria-disabled={upload.isPending || undefined}
            className="inline-flex h-10 cursor-pointer items-center gap-2 rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium hover:bg-raised has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent aria-disabled:cursor-wait aria-disabled:opacity-60"
          >
            <UploadIcon />
            {logoUrl ? t('replace') : t('upload')}
            <input id={inputId} type="file" accept="image/png,image/jpeg" onChange={choose} disabled={upload.isPending} aria-describedby={hintId} className="sr-only" />
          </label>
        </div>
      </div>
    </section>
  );
}

/** Địa chỉ app của trung tâm: chỉ đọc, địa chỉ là định danh công khai (link QR, danh bạ) nên không đổi sau khi đăng ký. */
function AddressCard({ slug }: { slug: string }) {
  const t = useTranslations('centerAdmin.branding');
  // `useOrigin` là origin của trang trung tâm đang mở, nên host đã có slug ở đầu (null lúc render ở server: chỉ hiện slug).
  const origin = useOrigin();
  const host = origin ? new URL(origin).host : slug;
  const suffix = host.startsWith(`${slug}.`) ? host.slice(slug.length) : '';
  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <h2 className="mb-2 text-sm font-medium">{t('address')}</h2>
      <div className="flex h-10 items-center justify-between gap-3 rounded-[var(--radius-control)] border border-border bg-raised px-3 text-base">
        <span className="min-w-0 truncate">
          <strong className="font-semibold">{slug}</strong>
          {suffix}
        </span>
        <span className="flex-none text-sm text-muted">{t('addressLocked')}</span>
      </div>
    </section>
  );
}

type PreviewTab = 'phone' | 'icon';

/** Xem trước (Figma V5-14): màn hình học sinh trên điện thoại và icon trên màn hình chính. Tên và màu lấy từ form, nên thấy trước khi lưu. */
function Preview({ name, color, icons, logoUrl }: { name: string; color: string; icons?: Branding['icons']; logoUrl?: string }) {
  const t = useTranslations('centerAdmin.branding');
  const [tab, setTab] = useState<PreviewTab>('phone');
  const style: CSSProperties & { '--brand': string } = { '--brand': color };

  return (
    <figure data-brand="" style={style} className="min-w-0 rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <figcaption className="text-base font-semibold">{t('preview')}</figcaption>
        <div role="group" aria-label={t('previewMode')} className="inline-flex rounded-[var(--radius-control)] bg-raised p-1">
          {(['phone', 'icon'] as const).map((value) => (
            <button
              key={value}
              type="button"
              aria-pressed={tab === value}
              onClick={() => setTab(value)}
              className={`h-9 rounded-[6px] px-3.5 text-sm font-medium transition-colors focus-visible:outline-2 focus-visible:outline-accent ${tab === value ? 'bg-surface text-ink shadow-sm' : 'text-muted hover:text-ink'}`}
            >
              {t(`tab.${value}`)}
            </button>
          ))}
        </div>
      </div>
      <div className="mt-5">{tab === 'phone' ? <PhonePreview name={name} color={color} logoUrl={logoUrl} /> : <HomeScreenPreview name={name} icons={icons} />}</div>
      <p className="mt-4 text-xs text-muted">{t('previewSample')}</p>
    </figure>
  );
}

/** Màn hình chính của học sinh thu nhỏ. Tên khoá, bài, % là dữ liệu mẫu (có ghi chú dưới khung), không lấy từ trung tâm. */
function PhonePreview({ name, color, logoUrl }: { name: string; color: string; logoUrl?: string }) {
  const t = useTranslations('centerAdmin.branding');
  const initial = appInitial(name);
  const world = WORLDS[0];
  return (
    <div className="mx-auto w-[250px] rounded-[36px] border-[8px] border-site-night bg-site-paper p-3.5 pb-8" aria-hidden="true">
      <div className="flex items-center gap-2">
        {logoUrl ? (
          // eslint-disable-next-line @next/next/no-img-element -- ảnh ở bucket công khai, không qua image optimizer
          <img src={logoUrl} alt="" width={28} height={28} className="size-7 rounded-[8px] object-contain" />
        ) : (
          <span className="flex size-7 items-center justify-center rounded-[8px] text-sm font-bold text-white" style={{ background: color }}>
            {initial}
          </span>
        )}
        <span className="min-w-0 truncate text-sm font-bold">{name}</span>
      </div>
      <div className="mt-3 overflow-hidden rounded-[16px] pb-3 text-center text-white shadow-[0_4px_0_rgba(0,0,0,0.18)]" style={{ background: color }}>
        {/* eslint-disable-next-line @next/next/no-img-element -- hành tinh tĩnh trong public, không qua image optimizer */}
        <img src={planetImage(world)} alt="" width={92} height={92} className="mx-auto mt-2 size-[92px] object-contain" />
        <p className="mt-1 text-[10px] font-bold tracking-wide uppercase">{t('sample.course')}</p>
        <p className="text-sm font-bold">{t('sample.lesson')}</p>
        <span className="mx-3 mt-2 block rounded-[10px] bg-white py-1.5 text-xs font-bold text-site-night">{t('sample.continue')}</span>
      </div>
      {(['flyers', 'scratch'] as const).map((key, index) => (
        <div key={key} className="mt-2 flex items-center gap-2 rounded-[12px] border border-site-line bg-white p-2">
          {/* eslint-disable-next-line @next/next/no-img-element -- hành tinh tĩnh trong public, không qua image optimizer */}
          <img src={planetImage(WORLDS[index + 1] ?? WORLDS[0])} alt="" width={32} height={32} className="size-8 flex-none object-contain" />
          <div className="min-w-0 text-[11px] leading-tight">
            <p className="truncate font-bold">{t(`sample.${key}`)}</p>
            <p className="text-muted">{t(`sample.${key}Progress`)}</p>
          </div>
        </div>
      ))}
    </div>
  );
}

/**
 * Icon và tên app như trên màn hình chính, theo đúng file api đã cắt: Android dùng icon maskable (bị cắt tròn), iPhone
 * dùng apple-touch (bo góc).
 */
function HomeScreenPreview({ name, icons }: { name: string; icons?: Branding['icons'] }) {
  const t = useTranslations('centerAdmin.branding');
  // Cùng cách cắt với gợi ý ở ô Tên app và `short_name` của manifest.
  const label = shortAppName(name);
  const initial = appInitial(name);
  const tiles: Array<{ key: 'android' | 'iphone'; src?: string; shape: string }> = [
    { key: 'android', src: icons?.maskable512, shape: 'rounded-full' },
    { key: 'iphone', src: icons?.appleTouch180, shape: 'rounded-[14px]' },
  ];

  return (
    <div className="flex justify-center gap-10 rounded-[var(--radius-card)] bg-site-night px-6 py-8">
      {tiles.map((icon) => (
        <div key={icon.key} className="flex w-[72px] flex-col items-center gap-1.5 text-white">
          {icon.src ? (
            // eslint-disable-next-line @next/next/no-img-element -- ảnh ở bucket công khai, không qua image optimizer
            <img src={icon.src} alt="" width={60} height={60} className={`size-[60px] ${icon.shape}`} />
          ) : (
            <span aria-hidden="true" className={`flex size-[60px] items-center justify-center bg-accent text-2xl font-semibold text-white ${icon.shape}`}>
              {initial}
            </span>
          )}
          <span className="w-full truncate text-center text-xs">{label}</span>
          <span className="text-[11px] text-white/70">{t(icon.key)}</span>
        </div>
      ))}
    </div>
  );
}
