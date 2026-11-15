'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useRouter } from 'next/navigation';
import { useId, useState, type ChangeEvent, type CSSProperties, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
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

/** Tên app, màu chính và logo (chỉ chủ trung tâm). Câu hỏi của màn hình: app của trung tâm trông thế nào với học sinh. */
export function BrandingScreen() {
  const t = useTranslations('centerAdmin.branding');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const branding = useQuery({ queryKey: BRANDING_KEY, queryFn: () => api.get<Branding>('/api/admin/branding') });

  return (
    <>
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
      <p className="mt-1 max-w-[640px] text-sm text-muted">{t('subtitle')}</p>
      <div className="mt-8 max-w-[1040px]">
        {branding.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : branding.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(branding.error)}</Notice>
            <Button onClick={() => branding.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : (
          <BrandingEditor saved={branding.data} />
        )}
      </div>
    </>
  );
}

/** Tên và màu đang sửa là state nháp, lấy giá trị đã lưu một lần lúc mở: lưu xong thì nháp đã trùng với giá trị mới. */
function BrandingEditor({ saved }: { saved: Branding }) {
  const t = useTranslations('centerAdmin.branding');
  const session = useAdminSession();
  const [appName, setAppName] = useState(saved.appName ?? '');
  const [color, setColor] = useState(saved.primaryColor ?? '');
  const previewName = appName.trim() || session.name;
  const previewColor = HEX.test(color) ? color : DEFAULT_COLOR;

  return (
    <div className="flex flex-col gap-8">
      <SettingsRow title={t('nameSection')} hint={t('nameSectionHint')}>
        <NameColorForm appName={appName} color={color} onAppName={setAppName} onColor={setColor} />
      </SettingsRow>
      <div className="border-t border-border" />
      <SettingsRow title={t('logoSection')} hint={t('logoSectionHint')}>
        <LogoPanel saved={saved} previewName={previewName} previewColor={previewColor} />
      </SettingsRow>
      {/* Trung tâm MOOV (kho giáo trình) không có app học sinh. */}
      {session.isMoov ? null : (
        <>
          <div className="border-t border-border" />
          <SettingsRow title={t('leaderboard.section')} hint={t('leaderboard.sectionHint')}>
            <LeaderboardSetting />
          </SettingsRow>
        </>
      )}
    </div>
  );
}

function NameColorForm(props: { appName: string; color: string; onAppName: (v: string) => void; onColor: (v: string) => void }) {
  const t = useTranslations('centerAdmin.branding');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const router = useRouter();
  const pickerId = useId();
  const colorValid = props.color === '' || HEX.test(props.color);

  const save = useMutation({
    mutationFn: () =>
      api.put<Branding>('/api/admin/branding', {
        appName: props.appName.trim() || null,
        primaryColor: props.color === '' ? null : props.color,
      }),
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
    <form onSubmit={submit} className="flex flex-col gap-4">
      {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
      <TextField label={t('appName')} name="appName" value={props.appName} onChange={(e) => props.onAppName(e.target.value)} maxLength={100} hint={t('appNameHint')} />
      <div className="flex items-end gap-3">
        <TextField
          label={t('color')}
          name="primaryColor"
          value={props.color}
          onChange={(e) => props.onColor(e.target.value.trim())}
          placeholder={DEFAULT_COLOR}
          maxLength={7}
          spellCheck={false}
          autoCapitalize="none"
          hint={colorValid ? t('colorHint') : undefined}
          error={colorValid ? undefined : t('colorHint')}
          className="w-44"
        />
        {/* Ô màu phẳng; bấm vào mở bảng chọn màu của trình duyệt (input nằm ẩn bên trong nhãn). */}
        <label
          htmlFor={pickerId}
          className="mb-[26px] block size-10 shrink-0 cursor-pointer rounded-[var(--radius-control)] border border-control has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent"
          style={{ background: HEX.test(props.color) ? props.color : DEFAULT_COLOR }}
        >
          <span className="sr-only">{t('colorPicker')}</span>
          <input
            id={pickerId}
            type="color"
            value={HEX.test(props.color) ? props.color.toLowerCase() : DEFAULT_COLOR}
            onChange={(e) => props.onColor(e.target.value)}
            className="sr-only"
          />
        </label>
      </div>
      <div className="flex items-center justify-end gap-3">
        {save.isSuccess ? (
          <span role="status" className="text-sm text-positive">
            {t('saved')}
          </span>
        ) : null}
        <Button type="submit" variant="primary" pending={save.isPending} disabled={!colorValid}>
          {t('save')}
        </Button>
      </div>
    </form>
  );
}

function LogoPanel({ saved, previewName, previewColor }: { saved: Branding; previewName: string; previewColor: string }) {
  const t = useTranslations('centerAdmin.branding');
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
      return api.putForm<Branding>('/api/admin/branding/logo', form);
    },
    onSuccess: (data) => {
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
    <div className="flex flex-col gap-5">
      {upload.isError ? <Notice tone="error">{errorText(upload.error)}</Notice> : null}
      {tooLarge ? <Notice tone="error">{t('logoHint')}</Notice> : null}
      {upload.isSuccess ? <Notice tone="success">{t('uploaded')}</Notice> : null}

      <div className="flex flex-wrap items-center gap-4">
        {logoUrl ? (
          // eslint-disable-next-line @next/next/no-img-element -- ảnh ở bucket công khai, không qua image optimizer (AGENTS.md)
          <img src={logoUrl} alt="" width={72} height={72} className="size-[72px] rounded-[var(--radius-card)] border border-border object-contain p-1" />
        ) : null}
        <div className="flex min-w-0 flex-1 flex-col items-start gap-2">
          {logoUrl ? null : <p className="text-sm text-muted">{t('noLogo')}</p>}
          <label
            htmlFor={inputId}
            aria-disabled={upload.isPending || undefined}
            className="inline-flex h-10 cursor-pointer items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium hover:bg-raised has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent aria-disabled:cursor-wait aria-disabled:opacity-60"
          >
            {logoUrl ? t('replace') : t('upload')}
            <input
              id={inputId}
              type="file"
              accept="image/png,image/jpeg"
              onChange={choose}
              disabled={upload.isPending}
              aria-describedby={hintId}
              className="sr-only"
            />
          </label>
          <p id={hintId} className="text-xs text-muted">
            {t('logoHint')}
          </p>
        </div>
      </div>

      <HomeScreenPreview name={previewName} color={previewColor} icons={saved.icons} />
    </div>
  );
}

/**
 * Icon và tên app như trên màn hình chính, theo đúng file api đã cắt: Android dùng icon maskable (bị cắt tròn), iPhone
 * dùng apple-touch (bo góc). Tên và màu lấy từ form đang sửa, nên thấy kết quả trước khi lưu.
 */
function HomeScreenPreview({ name, color, icons }: { name: string; color: string; icons?: Branding['icons'] }) {
  const t = useTranslations('centerAdmin.branding');
  // Màn hình chính chỉ hiện khoảng 12 ký tự đầu của tên app.
  const label = name.length > 12 ? `${name.slice(0, 11)}…` : name;
  const style: CSSProperties & { '--brand': string } = { '--brand': color };
  const initial = name.trim().charAt(0).toUpperCase();
  const tiles: Array<{ key: 'android' | 'iphone'; src?: string; shape: string }> = [
    { key: 'android', src: icons?.maskable512, shape: 'rounded-full' },
    { key: 'iphone', src: icons?.appleTouch180, shape: 'rounded-[14px]' },
  ];

  return (
    <figure data-brand="" style={style}>
      <figcaption className="text-sm font-medium">{t('preview')}</figcaption>
      <div className="mt-3 flex gap-10 rounded-[var(--radius-card)] bg-raised px-6 py-5">
        {tiles.map((icon) => (
          <div key={icon.key} className="flex w-[72px] flex-col items-center gap-1.5">
            {icon.src ? (
              // eslint-disable-next-line @next/next/no-img-element -- ảnh ở bucket công khai, không qua image optimizer
              <img src={icon.src} alt="" width={60} height={60} className={`size-[60px] ${icon.shape}`} />
            ) : (
              <span aria-hidden="true" className={`flex size-[60px] items-center justify-center bg-accent text-2xl font-semibold text-white ${icon.shape}`}>
                {initial}
              </span>
            )}
            <span className="w-full truncate text-center text-xs">{label}</span>
            <span className="text-[11px] text-muted">{t(icon.key)}</span>
          </div>
        ))}
      </div>
    </figure>
  );
}
