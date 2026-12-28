'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useRouter } from 'next/navigation';
import { useId, useState, type ChangeEvent, type CSSProperties, type FormEvent } from 'react';
import { defaultLocale, isLocale, type Locale } from '@/i18n/config';
import { api, ApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useImageLimit } from '@/shared/api/useImageLimit';
import { Button } from '@/shared/ui/Button';
import { CountrySelect } from '@/shared/ui/CountrySelect';
import { LanguageOptions } from '@/shared/ui/languageChoice';
import { appInitial, shortAppName } from '@/shared/appName';
import { Notice } from '@/shared/ui/Notice';
import { Switch } from '@/shared/ui/Switch';
import { brandVars, brandWarnings, CORNER_RADII, CORNER_STYLES, FONT_CHOICES, isHex, NODE_SHAPES, parseNodeShape, usableBackground, type CornerStyle, type NodeShape } from '@/shared/brand';
import { BRAND_PRESETS, matchPreset, type BrandTheme } from '@/shared/brandPresets';
import { tenantFont } from '@/shared/tenantFonts';
import { SignNode } from '@/features/student/ui/map/trail/SignNode';
import { mascotArt } from '@/features/student/ui/mascot';
import { findWorld, planetImage, WORLDS } from '@/shared/worlds';
import { SaveIcon, UploadIcon } from '@/shared/ui/icons';
import { useOrigin } from '@/shared/useOrigin';
import { SettingsRow } from '@/shared/ui/SettingsRow';
import { AppLayoutEditor } from './AppLayoutEditor';
import { CustomDomainCard } from './CustomDomainCard';
import { DIRECTORY_KEY } from './directoryKey';
import { LeaderboardSetting } from './LeaderboardSetting';
import { PrivacyPolicySetting } from './PrivacyPolicySetting';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useAdminSession } from './AdminContext';

type Branding = components['schemas']['BrandingResponse'];

const BRANDING_KEY = ['admin', 'branding'] as const;
const HEX = /^#[0-9a-fA-F]{6}$/;
/** Màu mặc định của app khi trung tâm chưa chọn: xanh MoovPark (globals.css). */
const DEFAULT_COLOR = '#074694';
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
  // Xét `data` chứ không xét `isError`: tải lại ngầm mà lỗi thì vẫn còn dữ liệu cũ, gỡ form ra là mất bản nháp.
  if (!branding.data) {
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
  return <BrandingTabs saved={branding.data} />;
}

/**
 * Hai phần của màn: giao diện (màu, logo, nút) và bố cục app (U6). Phần không chọn chỉ bị ẩn: gỡ ra là mất bản nháp chưa lưu. Trung tâm MOOV không có app học sinh nên không có bố cục.
 */
function BrandingTabs({ saved }: { saved: Branding }) {
  const t = useTranslations('centerAdmin.branding');
  const session = useAdminSession();
  const [part, setPart] = useState<'look' | 'layout'>('look');
  const [opened, setOpened] = useState(false);
  const look = <BrandingEditor saved={saved} title={t('title')} subtitle={t('subtitle')} />;
  if (session.isMoov) return look;
  return (
    <>
      <div role="group" aria-label={t('layout.tabs')} className="mb-6 inline-flex rounded-[var(--radius-control)] bg-raised p-1">
        {(['look', 'layout'] as const).map((value) => (
          <button
            key={value}
            type="button"
            aria-pressed={part === value}
            onClick={() => {
              setPart(value);
              if (value === 'layout') setOpened(true);
            }}
            className={`h-11 rounded-[6px] px-4 text-sm font-medium transition-colors focus-visible:outline-2 focus-visible:outline-accent ${part === value ? 'bg-surface text-ink shadow-sm' : 'text-muted hover:text-ink'}`}
          >
            {t(`layout.${value}`)}
          </button>
        ))}
      </div>
      <div hidden={part !== 'look'}>{look}</div>
      {opened ? (
        <div hidden={part !== 'layout'}>
          <AppLayoutEditor />
        </div>
      ) : null}
    </>
  );
}

/** Màu gợi ý của màu phụ và màu nền (nền chỉ gợi ý màu sáng: nền tối làm chữ app không đọc được). */
const ACCENT_SWATCHES = ['#1B9FB4', '#F5A524', '#1FA055', '#E84A4A', '#7B61FF', '#0EA5E9', '#EC4899'] as const;
const BACKGROUND_SWATCHES = ['#F2F6FB', '#FFFFFF', '#FFF8EE', '#F1FAF4', '#FDF2F8', '#F4F1FF'] as const;
/** Màu gợi ý của nút bản đồ: tránh cam (bài đang học) và xám (bài khoá). */
const NODE_SWATCHES = ['#1668CF', '#2A9D5C', '#0F8A96', '#7B61FF', '#8A4FBF', '#D6438F', '#C62F3E'] as const;
const GREETING_MAX = 80;
const MASCOT_CHOICES = ['robot', ...WORLDS.filter((world) => world.slug !== 'robot').map((world) => world.slug)] as const;

/**
 * Các lựa chọn đang sửa là state nháp, lấy giá trị đã lưu một lần lúc mở: lưu xong thì nháp đã trùng với giá trị mới. Một nút "Lưu thay đổi" ở đầu trang lưu tất cả (logo và ảnh bìa
 * tải lên là thao tác riêng, có hiệu lực ngay). Khung điện thoại bên phải đổi NGAY khi chọn, trước khi lưu (C4); chọn màu khó đọc thì báo ngay dưới ô màu.
 */
function BrandingEditor({ saved, title, subtitle }: { saved: Branding; title: string; subtitle: string }) {
  const t = useTranslations('centerAdmin.branding');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const router = useRouter();
  const session = useAdminSession();
  const [appName, setAppName] = useState(saved.appName ?? '');
  const [color, setColor] = useState(saved.primaryColor ?? '');
  const [accent, setAccent] = useState(saved.accentColor ?? '');
  const [background, setBackground] = useState(saved.backgroundColor ?? '');
  const [corner, setCorner] = useState<CornerStyle>(CORNER_STYLES.find((style) => style === saved.cornerStyle) ?? 'ROUNDED');
  const [font, setFont] = useState(saved.font ?? '');
  const [nodeShape, setNodeShape] = useState<NodeShape | ''>(parseNodeShape(saved.mapNodeShape) ?? '');
  const [nodeColor, setNodeColor] = useState(saved.mapNodeColor ?? '');
  const [greeting, setGreeting] = useState(saved.greeting ?? '');
  const [mascot, setMascot] = useState(saved.mascot ?? '');
  const [hideMoov, setHideMoov] = useState(saved.hideMoovBadge === true);
  const [locale, setLocale] = useState<Locale>(isLocale(saved.locale) ? saved.locale : defaultLocale);
  const [country, setCountry] = useState(saved.billingCountry ?? '');
  const previewName = appName.trim() || session.name;
  const previewColor = HEX.test(color) ? color : DEFAULT_COLOR;
  const colorValid = color === '' || HEX.test(color);
  const accentValid = accent === '' || HEX.test(accent);
  const backgroundValid = background === '' || HEX.test(background);
  const nodeColorValid = nodeColor === '' || HEX.test(nodeColor);
  const valid = colorValid && accentValid && backgroundValid && nodeColorValid;
  const warnings = brandWarnings({ primaryColor: color, accentColor: accent, backgroundColor: background });
  const nodeWarnings = brandWarnings({ mapNodeColor: nodeColor });
  const theme = { primaryColor: color, accentColor: accent, backgroundColor: background, cornerStyle: corner, font, mapNodeShape: nodeShape, mapNodeColor: nodeColor } as BrandTheme;

  const save = useMutation({
    mutationFn: () =>
      api.put<Branding>('/api/admin/branding', {
        appName: appName.trim() || null,
        primaryColor: color === '' ? null : color,
        accentColor: accent === '' ? null : accent,
        backgroundColor: background === '' ? null : background,
        cornerStyle: corner,
        font: font || null,
        greeting: greeting.trim() || null,
        mascot: mascot || null,
        hideMoovBadge: hideMoov,
        locale,
        billingCountry: country || null,
        // Chuỗi rỗng là về mặc định; null hay vắng là giữ nguyên.
        mapNodeShape: nodeShape,
        mapNodeColor: nodeColor,
      }),
    onSuccess: (data) => {
      queryClient.setQueryData(BRANDING_KEY, data);
      // Màn Danh bạ hiện quốc gia của trung tâm, đổi ở đây.
      void queryClient.invalidateQueries({ queryKey: DIRECTORY_KEY });
      // Tên và màu trong sidebar đến từ layout (server): tải lại để thấy ngay.
      router.refresh();
    },
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (valid) save.mutate();
  }
  /** Mọi lần sửa xoá thông báo "Đã lưu" và lỗi cũ: bản nháp mới chưa lưu. */
  function touch<T>(setter: (value: T) => void) {
    return (value: T) => {
      save.reset();
      setter(value);
    };
  }

  /** Bộ giao diện sẵn chỉ điền form: xem trước đổi ngay, bấm Lưu mới áp dụng. */
  function applyTheme(next: BrandTheme) {
    save.reset();
    setColor(next.primaryColor);
    setAccent(next.accentColor);
    setBackground(next.backgroundColor);
    setCorner(next.cornerStyle);
    setFont(next.font);
    setNodeShape(next.mapNodeShape);
    setNodeColor(next.mapNodeColor);
  }

  return (
    <>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="min-w-0">
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{title}</h1>
          <p className="mt-1 max-w-[640px] text-sm text-muted">{subtitle}</p>
          {session.isMoov ? null : (
            <a href="#privacy-policy" className="inline-flex min-h-11 items-center text-sm font-medium text-accent-ink underline underline-offset-4">
              {t('privacy.title')}
            </a>
          )}
        </div>
        <div className="flex items-center gap-3">
          {save.isSuccess ? (
            <span role="status" className="text-sm text-positive">
              {t('saved')}
            </span>
          ) : null}
          <Button type="submit" form={FORM_ID} variant="primary" pending={save.isPending} disabled={!valid}>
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
          <form id={FORM_ID} onSubmit={submit} className="flex flex-col gap-4">
            <PresetPicker active={matchPreset(theme)} onPick={applyTheme} />
            <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
              <NameColorFields appName={appName} color={color} onAppName={touch(setAppName)} onColor={touch(setColor)} colorValid={colorValid} />
            </section>
            <section aria-labelledby="brand-style-title" className="flex flex-col gap-5 rounded-[var(--radius-card)] border border-border bg-surface p-5">
              <h2 id="brand-style-title" className="text-base font-semibold">
                {t('style.title')}
              </h2>
              <ColorField id="accent" label={t('accent.label')} codeLabel={t('accent.code')} hint={t('accent.hint')} placeholder="#1B9FB4" swatches={ACCENT_SWATCHES} value={accent} valid={accentValid} onChange={touch(setAccent)} />
              <ColorField id="background" label={t('background.label')} codeLabel={t('background.code')} hint={t('background.hint')} placeholder="#F2F6FB" swatches={BACKGROUND_SWATCHES} value={background} valid={backgroundValid} onChange={touch(setBackground)} />
              {warnings.length > 0 ? (
                <ul className="flex flex-col gap-2" aria-label={t('warnings.title')}>
                  {warnings.map((warning) => (
                    <li key={warning}>
                      <Notice tone="warning">{t(`warnings.${warning}`)}</Notice>
                    </li>
                  ))}
                </ul>
              ) : null}
              <CornerField value={corner} onChange={touch(setCorner)} />
              <FontField value={font} onChange={touch(setFont)} />
            </section>
            <section aria-labelledby="brand-node-title" className="flex flex-col gap-5 rounded-[var(--radius-card)] border border-border bg-surface p-5">
              <h2 id="brand-node-title" className="text-base font-semibold">
                {t('node.title')}
              </h2>
              <NodeShapeField value={nodeShape} color={isHex(nodeColor) ? nodeColor : null} onChange={touch(setNodeShape)} />
              <ColorField id="node" label={t('node.color')} codeLabel={t('node.code')} hint={t('node.hint')} placeholder="#1668CF" swatches={NODE_SWATCHES} value={nodeColor} valid={nodeColorValid} onChange={touch(setNodeColor)} />
              {nodeWarnings.map((warning) => (
                <Notice key={warning} tone="warning">
                  {t(`warnings.${warning}`)}
                </Notice>
              ))}
            </section>
            <section aria-labelledby="brand-home-title" className="flex flex-col gap-5 rounded-[var(--radius-card)] border border-border bg-surface p-5">
              <h2 id="brand-home-title" className="text-base font-semibold">
                {t('home.title')}
              </h2>
              <TextField label={t('greeting.label')} name="greeting" value={greeting} maxLength={GREETING_MAX} onChange={(e) => touch(setGreeting)(e.target.value)} hint={t('greeting.hint', { count: Array.from(greeting).length, max: GREETING_MAX })} />
              <MascotField value={mascot} onChange={touch(setMascot)} />
              <Switch label={t('hideMoov.label')} hint={t('hideMoov.hint')} checked={hideMoov} onChange={touch(setHideMoov)} />
            </section>
          </form>
          <CoverPanel saved={saved} />
          <LanguageCountryCard locale={locale} country={country} onLocale={touch(setLocale)} onCountry={touch(setCountry)} />
          <LogoPanel saved={saved} />
          <AddressCard slug={session.slug} />
          {/* Tên miền riêng: trung tâm MOOV (kho giáo trình) không có app học sinh nên không có. */}
          {session.isMoov ? null : <CustomDomainCard />}
        </div>
        <Preview
          name={previewName}
          color={previewColor}
          brand={{ primaryColor: color, accentColor: accent, backgroundColor: background, cornerStyle: corner, font, greeting: greeting.trim(), mascot, coverUrl: saved.coverUrl ?? '', nodeShape, nodeColor }}
          icons={saved.icons}
          logoUrl={saved.logoUrl}
        />
      </div>

      {/* Trung tâm MOOV (kho giáo trình) không có app học sinh. */}
      {session.isMoov ? null : (
        <div className="mt-8 border-t border-border pt-8">
          <SettingsRow title={t('leaderboard.section')} hint={t('leaderboard.sectionHint')}>
            <LeaderboardSetting />
          </SettingsRow>
          <div id="privacy-policy" className="mt-8 scroll-mt-20 border-t border-border pt-8">
            <SettingsRow title={t('privacy.title')} hint={t('privacy.hint')}>
              <PrivacyPolicySetting />
            </SettingsRow>
          </div>
        </div>
      )}
    </>
  );
}

/** Màu chính, tên app. Màu chính là màu nút và thanh nhấn của app học sinh; chữ trên nút tự đổi trắng hay navy theo độ tương phản. */
function NameColorFields(props: { appName: string; color: string; colorValid: boolean; onAppName: (v: string) => void; onColor: (v: string) => void }) {
  const t = useTranslations('centerAdmin.branding');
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
      <ColorField id="primary" label={t('color')} codeLabel={t('colorCode')} pickerLabel={t('colorPicker')} hint={t('colorHint')} placeholder={DEFAULT_COLOR} swatches={SWATCHES} value={props.color} valid={props.colorValid} onChange={props.onColor} legacyLabels />
    </div>
  );
}

/**
 * Một màu thương hiệu: bảng màu gợi ý, ô nhập mã (dán thiếu '#' vẫn nhận), ô chọn màu của trình duyệt. Để trống là màu mặc định của Moov. `legacyLabels`: nhãn nút màu gợi ý chỉ là mã
 * (giữ nguyên cho màu chính); các màu khác ghi kèm tên màu vì cùng mã xuất hiện ở nhiều bảng.
 */
function ColorField({ id, label, codeLabel, pickerLabel, hint, placeholder, swatches, value, valid, onChange, legacyLabels = false }: {
  id: string;
  label: string;
  codeLabel: string;
  pickerLabel?: string;
  hint: string;
  placeholder: string;
  swatches: readonly string[];
  value: string;
  valid: boolean;
  onChange: (value: string) => void;
  legacyLabels?: boolean;
}) {
  const t = useTranslations('centerAdmin.branding');
  const pickerId = useId();
  const hexColor = isHex(value) ? value : null;
  return (
    <div>
      <p id={`${pickerId}-label`} className="mb-2 text-sm font-medium">
        {label}
      </p>
      <div className="flex flex-wrap items-center gap-2" role="group" aria-labelledby={`${pickerId}-label`}>
        {swatches.map((swatch) => {
          const selected = value.toLowerCase() === swatch.toLowerCase();
          return (
            <button
              key={swatch}
              type="button"
              aria-label={legacyLabels ? swatch : `${label} ${swatch}`}
              aria-pressed={selected}
              onClick={() => onChange(swatch)}
              style={{ background: swatch }}
              className={`size-8 flex-none rounded-[var(--radius-control)] border-2 transition-shadow focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${selected ? 'border-surface shadow-[0_0_0_2px_var(--primary)]' : 'border-control'}`}
            />
          );
        })}
        <input
          aria-label={codeLabel}
          name={`${id}Color`}
          value={value}
          onChange={(e) => {
            // Dán mã từ công cụ thiết kế thường không có '#': thêm giúp.
            const typed = e.target.value.trim();
            onChange(typed === '' || typed.startsWith('#') ? typed : `#${typed}`);
          }}
          placeholder={placeholder}
          spellCheck={false}
          autoCapitalize="none"
          aria-invalid={valid ? undefined : true}
          className="ml-1 block h-10 w-28 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track aria-invalid:border-negative"
        />
        {/* Ô màu phẳng; bấm vào mở bảng chọn màu của trình duyệt (input nằm ẩn bên trong nhãn). */}
        <label
          htmlFor={pickerId}
          className="block size-10 flex-none cursor-pointer rounded-[var(--radius-control)] border border-control has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent"
          style={{ background: hexColor ?? placeholder }}
        >
          <span className="sr-only">{pickerLabel ?? `${label}: ${t('colorPicker')}`}</span>
          <input id={pickerId} type="color" value={(hexColor ?? placeholder).toLowerCase()} onChange={(e) => onChange(e.target.value)} className="sr-only" />
        </label>
        {value !== '' ? (
          <button type="button" onClick={() => onChange('')} className="min-h-10 px-2 text-sm font-medium text-muted underline-offset-2 hover:text-ink hover:underline focus-visible:outline-2 focus-visible:outline-accent">
            {t('useDefault')}
          </button>
        ) : null}
      </div>
      <p className={`mt-2 text-xs ${valid ? 'text-muted' : 'text-negative'}`}>{hint}</p>
    </div>
  );
}

/** Kiểu bo góc của thẻ và nút trong app học sinh: ba lựa chọn, mỗi cái vẽ một ô minh hoạ đúng bán kính. */
function CornerField({ value, onChange }: { value: CornerStyle; onChange: (value: CornerStyle) => void }) {
  const t = useTranslations('centerAdmin.branding');
  const labelId = useId();
  return (
    <div>
      <p id={labelId} className="mb-2 text-sm font-medium">
        {t('corner.label')}
      </p>
      <div role="radiogroup" aria-labelledby={labelId} className="flex flex-wrap gap-2">
        {CORNER_STYLES.map((style) => (
          <button
            key={style}
            type="button"
            role="radio"
            aria-checked={value === style}
            onClick={() => onChange(style)}
            className={`flex min-h-12 items-center gap-3 rounded-[var(--radius-control)] border-2 px-3 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${value === style ? 'border-primary bg-raised' : 'border-border hover:bg-raised/50'}`}
          >
            <span aria-hidden="true" className="block size-7 border-2 border-ink/60 bg-surface" style={{ borderRadius: CORNER_RADII[style][0] / 2 }} />
            {t(`corner.${style}`)}
          </button>
        ))}
      </div>
    </div>
  );
}

/** Bộ giao diện sẵn: mỗi thẻ là ba màu và tên; bộ trùng khớp với form đang mở có dấu chọn. */
function PresetPicker({ active, onPick }: { active: string | null; onPick: (theme: BrandTheme) => void }) {
  const t = useTranslations('centerAdmin.branding');
  return (
    <section aria-labelledby="brand-presets-title" className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <h2 id="brand-presets-title" className="text-base font-semibold">
        {t('presets.title')}
      </h2>
      <p className="mt-1 text-sm text-muted">{t('presets.hint')}</p>
      <div role="group" aria-labelledby="brand-presets-title" className="mt-4 grid grid-cols-2 gap-3 sm:grid-cols-3">
        {BRAND_PRESETS.map(({ id, theme }) => {
          const colors = [theme.primaryColor || DEFAULT_COLOR, theme.accentColor || ACCENT_SWATCHES[0], theme.mapNodeColor || NODE_SWATCHES[0]];
          return (
            <button
              key={id}
              type="button"
              aria-pressed={active === id}
              onClick={() => onPick(theme)}
              className={`overflow-hidden rounded-[var(--radius-control)] border-2 text-left text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${active === id ? 'border-accent' : 'border-border hover:border-control'}`}
            >
              <span aria-hidden="true" className="flex h-12">
                {colors.map((shade, i) => (
                  <span key={i} className={i === 0 ? 'flex-[2]' : 'flex-1'} style={{ background: shade }} />
                ))}
              </span>
              <span className="block px-3 py-2.5">{t(`presets.${id}`)}</span>
            </button>
          );
        })}
      </div>
    </section>
  );
}

/** Hình nút bài trên bản đồ: nhân vật của từng thế giới (mặc định) hoặc một hình chung. Mỗi lựa chọn vẽ bằng đúng nút của app, theo màu đang chọn. */
function NodeShapeField({ value, color, onChange }: { value: NodeShape | ''; color: string | null; onChange: (value: NodeShape | '') => void }) {
  const t = useTranslations('centerAdmin.branding');
  const labelId = useId();
  return (
    <div>
      <p id={labelId} className="mb-2 text-sm font-medium">
        {t('node.shape')}
      </p>
      <div role="group" aria-labelledby={labelId} className="grid grid-cols-2 gap-2 sm:grid-cols-4">
        {(['', ...NODE_SHAPES] as const).map((shape) => (
          <button
            key={shape}
            type="button"
            aria-pressed={value === shape}
            onClick={() => onChange(shape)}
            className={`flex flex-col items-center gap-2 rounded-[var(--radius-control)] border-2 px-2 pt-4 pb-2.5 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${value === shape ? 'border-accent bg-accent-soft' : 'border-border hover:border-control'}`}
          >
            <span aria-hidden="true" className="relative block aspect-[240/202] w-20">
              <SignNode state="open" number={1} exam={false} stars={0} selected={false} world="robot" shape={shape || null} color={color} />
            </span>
            {t(`node.${shape || 'world'}`)}
          </button>
        ))}
      </div>
    </div>
  );
}

/** Font của app học sinh (đều có tiếng Việt). Chọn một font thì app chỉ tải đúng font đó. Mỗi tuỳ chọn hiện bằng chính font của nó. */
function FontField({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  const t = useTranslations('centerAdmin.branding');
  const id = useId();
  const picked = tenantFont(value);
  return (
    <div>
      <label htmlFor={id} className="mb-2 block text-sm font-medium">
        {t('font.label')}
      </label>
      <select
        id={id}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        className="block h-10 w-full max-w-sm rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors focus:border-accent focus:ring-2 focus:ring-accent-track"
      >
        <option value="">{t('font.default')}</option>
        {FONT_CHOICES.map((choice) => (
          <option key={choice} value={choice}>
            {choice}
          </option>
        ))}
      </select>
      <p className={`mt-2 text-lg ${picked?.className ?? ''}`} style={picked ? { fontFamily: `var(${picked.cssVar}), system-ui, sans-serif` } : undefined}>
        {t('font.sample')}
      </p>
    </div>
  );
}

/** Linh vật ở đầu trang chủ và màn đăng nhập của app: robot Moov hoặc hành tinh của một thế giới. Bấm lại để bỏ chọn. */
function MascotField({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  const t = useTranslations('centerAdmin.branding');
  const tWorld = useTranslations('student.worlds');
  const labelId = useId();
  return (
    <div>
      <p id={labelId} className="mb-2 text-sm font-medium">
        {t('mascot.label')}
      </p>
      <div role="group" aria-labelledby={labelId} className="grid grid-cols-4 gap-2 sm:grid-cols-8">
        {MASCOT_CHOICES.map((choice) => {
          const art = mascotArt(choice);
          const selected = value === choice;
          const name = choice === 'robot' ? t('mascot.robot') : tWorld(choice);
          return (
            <button
              key={choice}
              type="button"
              aria-pressed={selected}
              aria-label={name}
              title={name}
              onClick={() => onChange(selected ? '' : choice)}
              className={`grid aspect-square place-items-center rounded-[var(--radius-control)] border-2 p-1.5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${selected ? 'border-primary bg-raised' : 'border-border hover:bg-raised/50'}`}
            >
              {art ? (
                // eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer
                <img src={art.src} alt="" width={48} height={48} className="size-12 object-contain" />
              ) : null}
            </button>
          );
        })}
      </div>
      <p className="mt-2 text-xs text-muted">{value ? t('mascot.chosen', { name: value === 'robot' ? t('mascot.robot') : findWorld(value) ? tWorld(value) : value }) : t('mascot.none')}</p>
    </div>
  );
}

/** Câu báo lỗi tải ảnh bìa: mã lỗi ảnh dùng chung với logo (câu "tối đa 2 MB" của logo sai với ảnh bìa), nên hai mã này có câu riêng. */
function coverUploadError(error: unknown, invalid: string, tooLarge: string, fallback: (error: unknown) => string): string {
  if (error instanceof ApiError && error.code === 'INVALID_IMAGE') return invalid;
  if (error instanceof ApiError && error.code === 'IMAGE_TOO_LARGE') return tooLarge;
  return fallback(error);
}

/** Ảnh bìa trang chủ học sinh: tải lên và gỡ có hiệu lực ngay (như logo), không chờ "Lưu thay đổi". */
function CoverPanel({ saved }: { saved: Branding }) {
  const t = useTranslations('centerAdmin.branding');
  const limit = useImageLimit('cover');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const router = useRouter();
  const inputId = useId();
  const hintId = useId();
  const [tooLarge, setTooLarge] = useState(false);
  const upload = useMutation({
    mutationFn: (file: File) => {
      const form = new FormData();
      form.append('file', file);
      return api.putForm<Branding>('/api/admin/branding/cover', form);
    },
    onSuccess: (data) => {
      queryClient.setQueryData(BRANDING_KEY, data);
      router.refresh();
    },
  });
  const remove = useMutation({
    mutationFn: () => api.del<Branding>('/api/admin/branding/cover'),
    onSuccess: (data) => {
      queryClient.setQueryData(BRANDING_KEY, data);
      router.refresh();
    },
  });

  function choose(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    const rejected = limit.tooLarge(file);
    setTooLarge(rejected);
    if (!rejected) upload.mutate(file);
  }

  const coverUrl = saved.coverUrl;
  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5" aria-labelledby={`${inputId}-title`}>
      <h2 id={`${inputId}-title`} className="mb-3 text-sm font-medium">
        {t('cover.title')}
      </h2>
      {upload.isError ? <div className="mb-3"><Notice tone="error">{coverUploadError(upload.error, t('cover.invalid'), t('cover.tooLarge', { size: limit.size }), errorText)}</Notice></div> : null}
      {remove.isError ? <div className="mb-3"><Notice tone="error">{errorText(remove.error)}</Notice></div> : null}
      {tooLarge ? <div className="mb-3"><Notice tone="error">{t('cover.tooLarge', { size: limit.size })}</Notice></div> : null}
      <div className="flex flex-wrap items-center gap-4 rounded-[var(--radius-card)] border border-dashed border-control p-4">
        {coverUrl ? (
          // eslint-disable-next-line @next/next/no-img-element -- ảnh ở bucket công khai, không qua image optimizer (AGENTS.md)
          <img src={coverUrl} alt={t('cover.alt')} width={160} height={64} className="h-16 w-40 flex-none rounded-[var(--radius-control)] border border-border object-cover" />
        ) : null}
        <div className="flex min-w-0 flex-1 flex-col items-start gap-2">
          {coverUrl ? null : <p className="text-sm text-muted">{t('cover.none')}</p>}
          <p id={hintId} className="text-xs text-muted">
            {t('cover.hint', { size: limit.size })}
          </p>
          <div className="flex flex-wrap gap-2">
            <label
              htmlFor={inputId}
              aria-disabled={upload.isPending || undefined}
              className="inline-flex h-10 cursor-pointer items-center gap-2 rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium hover:bg-raised has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent aria-disabled:cursor-wait aria-disabled:opacity-60"
            >
              <UploadIcon />
              {coverUrl ? t('cover.replace') : t('cover.upload')}
              <input id={inputId} type="file" accept="image/png,image/jpeg" onChange={choose} disabled={upload.isPending} aria-describedby={hintId} className="sr-only" />
            </label>
            {coverUrl ? (
              <Button variant="ghost" pending={remove.isPending} onClick={() => remove.mutate()}>
                {t('cover.remove')}
              </Button>
            ) : null}
          </div>
        </div>
      </div>
    </section>
  );
}

/**
 * Ngôn ngữ app học sinh (khi em chưa tự chọn) và nước thanh toán (C1). Nước quyết định cổng: Việt Nam VNPAY bằng VND, nước khác PayPal bằng USD;
 * api từ chối đổi khi còn đơn nạp chờ thanh toán (`BILLING_COUNTRY_LOCKED`).
 */
function LanguageCountryCard(props: { locale: Locale; country: string; onLocale: (v: Locale) => void; onCountry: (v: string) => void }) {
  const t = useTranslations('centerAdmin.branding');
  const selectId = useId();
  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <div className="flex flex-col gap-5">
        <div>
          <label htmlFor={selectId} className="mb-2 block text-sm font-medium">
            {t('locale')}
          </label>
          <select
            id={selectId}
            value={props.locale}
            onChange={(event) => props.onLocale(event.target.value as Locale)}
            aria-describedby={`${selectId}-hint`}
            className="block h-11 w-full max-w-xs rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors focus:border-accent focus:ring-2 focus:ring-accent-track lg:h-10"
          >
            <LanguageOptions />
          </select>
          <p id={`${selectId}-hint`} className="mt-1.5 text-xs text-muted">{t('localeHint')}</p>
        </div>
        <CountrySelect label={t('country')} value={props.country} onChange={props.onCountry} hint={t('countryHint')} />
      </div>
    </section>
  );
}

function LogoPanel({ saved }: { saved: Branding }) {
  const t = useTranslations('centerAdmin.branding');
  const limit = useImageLimit('logo');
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
    const rejected = limit.tooLarge(file);
    setTooLarge(rejected);
    if (!rejected) upload.mutate(file);
  }

  const logoUrl = saved.logoUrl;
  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5" aria-labelledby={`${inputId}-title`}>
      <h2 id={`${inputId}-title`} className="mb-3 text-sm font-medium">
        {t('logoSection')}
      </h2>
      {upload.isError ? <div className="mb-3"><Notice tone="error">{errorText(upload.error)}</Notice></div> : null}
      {tooLarge ? <div className="mb-3"><Notice tone="error">{t('logoHint', { size: limit.size })}</Notice></div> : null}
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
            {t('logoHint', { size: limit.size })}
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

type PreviewTab = 'phone' | 'map' | 'icon';

type PreviewBrand = { primaryColor: string; accentColor: string; backgroundColor: string; cornerStyle: string; font: string; greeting: string; mascot: string; coverUrl: string; nodeShape: NodeShape | ''; nodeColor: string };

/**
 * Xem trước: màn hình chính học sinh trên điện thoại và icon trên màn hình chính. Mọi lựa chọn lấy từ form nên thấy NGAY khi chọn, trước khi lưu (C4). Khung điện thoại dùng đúng
 * `.kid-scope` và `brandVars` của app thật, nên màu, bo góc, font và nền hiện giống app; riêng thẻ khoá học mẫu là hình minh hoạ, không phải màn thật.
 */
function Preview({ name, color, brand, icons, logoUrl }: { name: string; color: string; brand: PreviewBrand; icons?: Branding['icons']; logoUrl?: string }) {
  const t = useTranslations('centerAdmin.branding');
  const [tab, setTab] = useState<PreviewTab>('phone');
  const style: CSSProperties & { '--brand': string } = { '--brand': color };

  return (
    <figure data-brand="" style={style} className="min-w-0 rounded-[var(--radius-card)] border border-border bg-surface p-5 xl:sticky xl:top-4 xl:self-start">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <figcaption className="text-base font-semibold">{t('preview')}</figcaption>
        <div role="group" aria-label={t('previewMode')} className="inline-flex rounded-[var(--radius-control)] bg-raised p-1">
          {(['phone', 'map', 'icon'] as const).map((value) => (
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
      <div className="mt-5">{tab === 'phone' ? <PhonePreview name={name} brand={brand} logoUrl={logoUrl} /> : tab === 'map' ? <MapPreview brand={brand} /> : <HomeScreenPreview name={name} icons={icons} />}</div>
      <p className="mt-4 text-xs text-muted">{t('previewSample')}</p>
    </figure>
  );
}

/** Màn hình chính của học sinh thu nhỏ. Tên khoá, bài, % là dữ liệu mẫu (có ghi chú dưới khung), không lấy từ trung tâm. */
function PhonePreview({ name, brand, logoUrl }: { name: string; brand: PreviewBrand; logoUrl?: string }) {
  const t = useTranslations('centerAdmin.branding');
  const initial = appInitial(name);
  const font = tenantFont(brand.font);
  const mascot = mascotArt(brand.mascot);
  const background = usableBackground(brand.backgroundColor);
  const vars: Record<string, string> = brandVars(brand);
  if (font) vars['--font-tenant'] = `var(${font.cssVar})`;
  const style = vars as CSSProperties;
  const world = WORLDS[0];
  return (
    <div className={`kid-scope mx-auto w-[260px] ${font?.className ?? ''}`} data-font={font ? '' : undefined} style={style} aria-hidden="true" data-testid="branding-phone">
      <div className="overflow-hidden rounded-[36px] border-[8px] border-site-night p-3.5 pb-6" style={{ background: background ?? 'var(--site-paper)' }}>
        <div className="flex items-center gap-2">
          {logoUrl ? (
            // eslint-disable-next-line @next/next/no-img-element -- ảnh ở bucket công khai, không qua image optimizer
            <img src={logoUrl} alt="" width={28} height={28} className="size-7 rounded-[8px] object-contain" />
          ) : (
            <span className="flex size-7 items-center justify-center rounded-[8px] bg-primary text-sm font-bold">{initial}</span>
          )}
          <span className="min-w-0 truncate text-sm font-bold text-site-ink">{name}</span>
        </div>
        {brand.coverUrl || brand.greeting || mascot ? (
          <div className={`relative isolate mt-3 flex min-h-[76px] items-center gap-2 overflow-hidden rounded-[var(--radius-card)] px-3 py-2 ${brand.coverUrl ? 'text-white' : 'bg-accent-soft text-site-ink'}`}>
            {brand.coverUrl ? (
              <>
                {/* eslint-disable-next-line @next/next/no-img-element -- ảnh ở bucket công khai, không qua image optimizer */}
                <img src={brand.coverUrl} alt="" width={1600} height={533} className="absolute inset-0 -z-20 h-full w-full object-cover" />
                <div className="absolute inset-0 -z-10 bg-gradient-to-r from-black/60 via-black/30 to-transparent" />
              </>
            ) : null}
            {brand.greeting ? <p className="min-w-0 flex-1 text-xs leading-tight font-bold break-words">{brand.greeting}</p> : <span className="flex-1" />}
            {/* eslint-disable-next-line @next/next/no-img-element -- hình tĩnh trong public, không qua image optimizer */}
            {mascot ? <img src={mascot.src} alt="" width={mascot.width} height={mascot.height} className="h-14 w-auto shrink-0 object-contain" /> : null}
          </div>
        ) : null}
        <div className="bg-primary mt-3 overflow-hidden rounded-[var(--radius-card)] pb-3 text-center shadow-[0_4px_0_rgba(0,0,0,0.18)]">
          {/* eslint-disable-next-line @next/next/no-img-element -- hành tinh tĩnh trong public, không qua image optimizer */}
          <img src={planetImage(world)} alt="" width={80} height={80} className="mx-auto mt-2 size-20 object-contain" />
          <p className="mt-1 text-[10px] font-bold tracking-wide uppercase">{t('sample.course')}</p>
          <p className="text-sm font-bold">{t('sample.lesson')}</p>
          <span className="mx-3 mt-2 block rounded-[var(--radius-control)] bg-white py-1.5 text-xs font-bold text-site-night">{t('sample.continue')}</span>
        </div>
        {(['flyers', 'scratch'] as const).map((key, index) => (
          <div key={key} className="mt-2 flex items-center gap-2 rounded-[var(--radius-card)] border border-border bg-white p-2">
            {/* eslint-disable-next-line @next/next/no-img-element -- hành tinh tĩnh trong public, không qua image optimizer */}
            <img src={planetImage(WORLDS[index + 1] ?? WORLDS[0])} alt="" width={32} height={32} className="size-8 flex-none object-contain" />
            <div className="min-w-0 flex-1 text-[11px] leading-tight text-site-ink">
              <p className="truncate font-bold">{t(`sample.${key}`)}</p>
              <p className="text-muted">{t(`sample.${key}Progress`)}</p>
              <span className="mt-1 block h-1.5 overflow-hidden rounded-full bg-accent-track">
                <span className="block h-full rounded-full bg-accent" style={{ width: index === 0 ? '62%' : '28%' }} />
              </span>
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}

const MAP_SAMPLE = [
  { key: '4', state: 'locked', x: 68, y: 15 },
  { key: '3', state: 'open', x: 32, y: 38 },
  { key: '2', state: 'current', x: 68, y: 61 },
  { key: '1', state: 'done', x: 32, y: 84 },
] as const;

/** Bản đồ thu nhỏ: đủ bốn trạng thái của nút trên ảnh đường mòn thật. Tên bài là dữ liệu mẫu. */
function MapPreview({ brand }: { brand: PreviewBrand }) {
  const t = useTranslations('centerAdmin.branding');
  const font = tenantFont(brand.font);
  const vars: Record<string, string> = brandVars(brand);
  if (font) vars['--font-tenant'] = `var(${font.cssVar})`;
  return (
    <div className={`kid-scope mx-auto w-[260px] ${font?.className ?? ''}`} data-font={font ? '' : undefined} style={vars as CSSProperties} aria-hidden="true" data-testid="branding-map">
      <div className="relative h-[440px] overflow-hidden rounded-[36px] border-[8px] border-site-night">
        {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh trong public, không qua image optimizer */}
        <img src="/site/trail/robot/road-sm.webp" alt="" width={512} height={720} loading="lazy" className="absolute inset-0 size-full object-cover" />
        {MAP_SAMPLE.map((node) => (
          <span key={node.key} className="absolute aspect-[240/202] w-[116px] -translate-x-1/2 -translate-y-1/2" style={{ left: `${node.x}%`, top: `${node.y}%` }}>
            <SignNode state={node.state} number={Number(node.key)} exam={false} stars={3} selected={false} world="robot" shape={brand.nodeShape || null} color={isHex(brand.nodeColor) ? brand.nodeColor : null} />
            <span className="absolute inset-x-[6%] top-[56%] grid h-[33%] place-items-center text-center font-display text-[11px] leading-[1.15] font-bold text-white">{t(`sample.map.${node.key}`)}</span>
          </span>
        ))}
      </div>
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
