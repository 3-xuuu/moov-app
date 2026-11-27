'use client';

/* eslint-disable @next/next/no-img-element -- ảnh thế giới do Moov admin tải lên, URL công khai của storage, không qua image optimizer */
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useId, useState, type ChangeEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { FormDialog } from '@/shared/ui/FormDialog';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { Switch } from '@/shared/ui/Switch';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type World = components['schemas']['World'];

const KEY = ['moov-admin', 'worlds'] as const;
const KINDS = ['planet', 'map', 'print'] as const;
type Kind = (typeof KINDS)[number];
/** Khớp `WorldService.MAX_IMAGE_BYTES`: api từ chối ảnh lớn hơn, nên báo ngay ở trình duyệt. */
const MAX_IMAGE_BYTES = 2 * 1024 * 1024;
const URL_OF: Record<Kind, (world: World) => string | undefined> = { planet: (w) => w.planetImageUrl, map: (w) => w.mapImageUrl, print: (w) => w.printImageUrl };

/**
 * Thư viện thế giới (B20; api `/api/moov-admin/worlds`): các hành tinh học sinh thấy khi chọn khoá. Moov admin thêm, sửa tên và mô tả, đổi thứ tự,
 * ẩn (không xoá: bản xuất bản cũ giữ mã) và tải ba ảnh: hành tinh, nền bản đồ, ảnh thẻ in. Thiếu ảnh thì app dùng ảnh mặc định có sẵn.
 */
export function WorldsScreen() {
  const t = useTranslations('moovAdmin.worlds');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const worlds = useQuery({ queryKey: KEY, queryFn: () => api.get<World[]>('/api/moov-admin/worlds'), staleTime: 0 });
  const [dialog, setDialog] = useState<{ kind: 'create' } | { kind: 'edit'; world: World } | null>(null);

  return (
    <>
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
          <p className="mt-1 max-w-[720px] text-sm text-muted">{t('subtitle')}</p>
        </div>
        <Button variant="primary" onClick={() => setDialog({ kind: 'create' })}>
          {t('add')}
        </Button>
      </div>

      <div className="mt-5">
        {worlds.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : worlds.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(worlds.error)}</Notice>
            <Button onClick={() => worlds.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : (
          <ul aria-label={t('title')} className="grid gap-4 lg:grid-cols-2">
            {worlds.data.map((world) => (
              <WorldCard key={world.slug} world={world} onEdit={() => setDialog({ kind: 'edit', world })} />
            ))}
          </ul>
        )}
      </div>

      {dialog?.kind === 'create' ? <WorldDialog world={null} onClose={() => setDialog(null)} /> : null}
      {dialog?.kind === 'edit' ? <WorldDialog world={dialog.world} onClose={() => setDialog(null)} /> : null}
    </>
  );
}

function WorldCard({ world, onEdit }: { world: World; onEdit: () => void }) {
  const t = useTranslations('moovAdmin.worlds');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const slug = world.slug ?? '';
  const toggle = useMutation({
    mutationFn: (active: boolean) => api.patch<World>(`/api/moov-admin/worlds/${encodeURIComponent(slug)}`, { active }),
    onSettled: () => {
      void queryClient.invalidateQueries({ queryKey: KEY });
    },
  });
  return (
    <li className="flex flex-col gap-4 rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0">
          <h2 className="text-base font-semibold">
            {world.nameVi} <span className="font-normal text-muted">· {world.nameEn}</span>
          </h2>
          <p className="num mt-0.5 text-[13px] text-muted">
            {slug} · {t('position', { n: world.position ?? 0 })}
          </p>
        </div>
        <StatusPill tone={world.active ? 'positive' : 'neutral'}>{world.active ? t('visible') : t('hidden')}</StatusPill>
      </div>
      {world.descriptionVi ? <p className="text-sm text-muted">{world.descriptionVi}</p> : null}
      <div className="grid grid-cols-3 gap-3">
        {KINDS.map((kind) => (
          <ImageSlot key={kind} slug={slug} kind={kind} url={URL_OF[kind](world)} name={world.nameVi ?? slug} />
        ))}
      </div>
      <Switch label={t('showLabel')} hint={t('showHint')} checked={world.active ?? false} disabled={toggle.isPending} onChange={(next) => toggle.mutate(next)} />
      {toggle.isError ? <Notice tone="error">{errorText(toggle.error)}</Notice> : null}
      <div>
        <Button onClick={onEdit}>{t('edit', { name: world.nameVi ?? slug })}</Button>
      </div>
    </li>
  );
}

function ImageSlot({ slug, kind, url, name }: { slug: string; kind: Kind; url: string | undefined; name: string }) {
  const t = useTranslations('moovAdmin.worlds');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const inputId = useId();
  const [tooLarge, setTooLarge] = useState(false);
  const upload = useMutation({
    mutationFn: (file: File) => {
      const form = new FormData();
      form.append('file', file);
      return api.postForm<World>(`/api/moov-admin/worlds/${encodeURIComponent(slug)}/images/${kind}`, form);
    },
    onSettled: () => {
      void queryClient.invalidateQueries({ queryKey: KEY });
    },
  });
  function choose(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    setTooLarge(file.size > MAX_IMAGE_BYTES);
    if (file.size <= MAX_IMAGE_BYTES) upload.mutate(file);
  }
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <div className="grid aspect-square place-items-center overflow-hidden rounded-[var(--radius-control)] border border-border bg-raised">
        {url ? <img src={url} alt={t('imageAlt', { kind: t(`kind.${kind}`), name })} className="size-full object-cover" /> : <span className="px-2 text-center text-xs text-muted">{t('defaultImage')}</span>}
      </div>
      <p className="text-xs font-medium">{t(`kind.${kind}`)}</p>
      {/* Ô file thật nằm TRƯỚC nhãn để `peer-focus-visible` hiện khung focus trên nhãn khi bàn phím dừng ở ô file. */}
      <input id={inputId} type="file" accept="image/png,image/jpeg,image/webp" className="peer sr-only" onChange={choose} />
      <label htmlFor={inputId} className="inline-flex h-9 cursor-pointer items-center justify-center rounded-[var(--radius-control)] border border-control bg-surface px-2 text-center text-xs font-medium hover:bg-raised peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-accent">
        {upload.isPending ? t('uploading') : t('upload', { kind: t(`kind.${kind}`) })}
      </label>
      {tooLarge ? <p role="alert" className="text-xs text-negative">{t('tooLarge')}</p> : null}
      {upload.isError ? <p role="alert" className="text-xs text-negative">{errorText(upload.error)}</p> : null}
    </div>
  );
}

function WorldDialog({ world, onClose }: { world: World | null; onClose: () => void }) {
  const t = useTranslations('moovAdmin.worlds.dialog');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const creating = world === null;
  const save = useMutation({
    mutationFn: (form: FormData) => {
      const text = (name: string) => String(form.get(name) ?? '').trim();
      const body = { nameVi: text('nameVi'), nameEn: text('nameEn'), descriptionVi: text('descriptionVi'), descriptionEn: text('descriptionEn'), position: Number(form.get('position') ?? 0) };
      return creating
        ? api.post<World>('/api/moov-admin/worlds', { slug: text('slug'), ...body })
        : api.patch<World>(`/api/moov-admin/worlds/${encodeURIComponent(world.slug ?? '')}`, body);
    },
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: KEY });
      onClose();
    },
  });
  return (
    <FormDialog
      title={creating ? t('createTitle') : t('editTitle', { name: world.nameVi ?? '' })}
      description={creating ? t('createDescription') : undefined}
      submitLabel={creating ? t('create') : t('save')}
      cancelLabel={t('cancel')}
      pending={save.isPending}
      error={save.isError ? errorText(save.error) : null}
      onSubmit={(form) => save.mutate(form)}
      onCancel={onClose}
    >
      {creating ? <TextField label={t('slug')} hint={t('slugHint')} name="slug" required pattern="[a-z][a-z0-9\-]{1,19}" maxLength={20} autoFocus autoComplete="off" /> : null}
      <TextField label={t('nameVi')} name="nameVi" required maxLength={100} defaultValue={world?.nameVi ?? ''} autoFocus={!creating} />
      <TextField label={t('nameEn')} name="nameEn" required maxLength={100} defaultValue={world?.nameEn ?? ''} />
      <TextField label={t('descriptionVi')} name="descriptionVi" maxLength={2000} defaultValue={world?.descriptionVi ?? ''} />
      <TextField label={t('descriptionEn')} name="descriptionEn" maxLength={2000} defaultValue={world?.descriptionEn ?? ''} />
      <TextField label={t('position')} hint={t('positionHint')} name="position" type="number" inputMode="numeric" min={0} max={10000} step={1} required defaultValue={world?.position ?? 0} className="num max-w-[160px]" />
    </FormDialog>
  );
}
