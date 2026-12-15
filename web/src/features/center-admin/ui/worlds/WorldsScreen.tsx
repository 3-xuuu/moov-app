'use client';

import { useMutation, useQueryClient } from '@tanstack/react-query';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import { Button, SECONDARY_BUTTON } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { FormDialog } from '@/shared/ui/FormDialog';
import { Notice } from '@/shared/ui/Notice';
import { PlanetArt } from '@/shared/ui/PlanetArt';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { findWorld, WORLDS } from '@/shared/worlds';
import { useWorldError, useWorldTemplates, useWorlds, worldsKey, type WorldDetail, type WorldSummary } from './worldsApi';

/**
 * Thế giới của trung tâm (W4): danh sách thế giới riêng (mỗi thẻ: trạng thái, số khoá đang dùng, số phòng), chép từ một trong 8 mẫu của Moov, nhân đôi, lưu trữ. Soạn ở `WorldEditorScreen`.
 * Moov chỉ còn là mẫu: mỗi trung tâm tự làm thế giới của mình để các app không giống hệt nhau.
 */
export function WorldsScreen() {
  const t = useTranslations('centerAdmin.worlds');
  const tCommon = useTranslations('common');
  const errorText = useWorldError();
  const queryClient = useQueryClient();
  const worlds = useWorlds();
  const [creating, setCreating] = useState(false);
  const [archiving, setArchiving] = useState<WorldSummary | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [problem, setProblem] = useState<string | null>(null);

  const duplicate = useMutation({
    mutationFn: (id: string) => api.post<WorldDetail>(`/api/admin/worlds/${id}/duplicate`),
    onSuccess: async (copy) => {
      setProblem(null);
      setNotice(t('duplicated', { name: copy.name }));
      await queryClient.invalidateQueries({ queryKey: worldsKey });
    },
    onError: (error) => {
      setNotice(null);
      setProblem(errorText(error));
    },
  });

  return (
    <div>
      <div className="flex flex-wrap items-start justify-between gap-x-6 gap-y-3">
        <div className="min-w-0">
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
          <p className="mt-1 max-w-[640px] text-sm text-muted">{t('subtitle')}</p>
        </div>
        <Button variant="primary" onClick={() => setCreating(true)}>
          {t('create')}
        </Button>
      </div>

      <div className="mt-6 flex min-w-0 flex-col gap-4">
        {notice ? <Notice tone="success">{notice}</Notice> : null}
        {problem ? <Notice tone="error">{problem}</Notice> : null}

        {worlds.isPending ? (
          <p role="status" className="text-sm text-muted">
            {tCommon('loading')}
          </p>
        ) : worlds.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(worlds.error)}</Notice>
            <Button onClick={() => worlds.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : worlds.data.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-6 text-sm text-muted">{t('empty')}</p>
        ) : (
          <ul className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
            {worlds.data.map((world) => (
              <WorldCard key={world.id} world={world} busy={duplicate.isPending} onDuplicate={() => duplicate.mutate(world.id)} onArchive={() => setArchiving(world)} />
            ))}
          </ul>
        )}
      </div>

      {creating ? <CreateDialog onCancel={() => setCreating(false)} /> : null}
      {archiving ? (
        <ArchiveDialog
          world={archiving}
          onCancel={() => setArchiving(null)}
          onDone={async () => {
            setArchiving(null);
            setProblem(null);
            setNotice(t('archived'));
            await queryClient.invalidateQueries({ queryKey: worldsKey });
          }}
        />
      ) : null}
    </div>
  );
}

function WorldCard({ world, busy, onDuplicate, onArchive }: { world: WorldSummary; busy: boolean; onDuplicate: () => void; onArchive: () => void }) {
  const t = useTranslations('centerAdmin.worlds');
  const tWorld = useTranslations('student.worlds');
  const info = findWorld(world.baseWorld);
  const status = world.publishedVersion === 0 ? 'draft' : world.unpublishedChanges ? 'changes' : 'published';
  return (
    <li className="flex min-w-0 flex-col overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface">
      {info ? <PlanetArt world={info} size={72} className="h-[104px]" /> : null}
      <div className="flex min-w-0 flex-1 flex-col gap-2 p-4">
        <h2 className="truncate text-base font-semibold">
          <Link href={`/admin/worlds/${world.id}`} className="hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent">
            {world.name}
          </Link>
        </h2>
        <div className="flex flex-wrap items-center gap-2">
          <StatusPill tone={status === 'published' ? 'positive' : status === 'changes' ? 'warning' : 'neutral'}>{t(`status.${status}`)}</StatusPill>
          <span className="text-xs text-muted">{info ? t('basedOn', { world: tWorld(info.slug) }) : null}</span>
        </div>
        <p className="num text-[13px] text-muted">{world.kind === 'trail' ? t('stats_trail', { pins: world.pins, courses: world.courses }) : t('stats', { rooms: world.rooms, courses: world.courses })}</p>
        <div className="mt-auto flex flex-wrap gap-2 pt-2">
          <Link href={`/admin/worlds/${world.id}`} className={`inline-flex h-10 items-center rounded-[var(--radius-control)] px-4 text-sm font-medium focus-visible:outline-2 focus-visible:outline-accent ${SECONDARY_BUTTON}`}>
            {t('edit')}
          </Link>
          <Button onClick={onDuplicate} disabled={busy}>
            {t('duplicate')}
          </Button>
          <Button variant="danger" onClick={onArchive}>
            {t('archive')}
          </Button>
        </div>
      </div>
    </li>
  );
}

/** Chọn mẫu Moov rồi đặt tên; tạo xong mở thẳng trình soạn. */
function CreateDialog({ onCancel }: { onCancel: () => void }) {
  const t = useTranslations('centerAdmin.worlds');
  const tWorld = useTranslations('student.worlds');
  const errorText = useWorldError();
  const router = useRouter();
  const queryClient = useQueryClient();
  const templates = useWorldTemplates();
  // Chỉ mẫu api đang cho chép (Moov admin có thể ẩn một thế giới): chọn mẫu ẩn thì api từ chối.
  const available = WORLDS.filter((world) => !templates.data || templates.data.some((template) => template.slug === world.slug));
  const [picked, setPicked] = useState<string | null>(null);
  const template = available.some((world) => world.slug === picked) ? picked! : (available[0]?.slug ?? WORLDS[0].slug);
  // Tên gợi ý theo mẫu, cho tới khi người dùng tự gõ.
  const [typed, setTyped] = useState<string | null>(null);
  // Mặc định đường mòn khi mẫu của thế giới có; thế giới chưa có mẫu đường mòn thì chỉ còn kiểu phòng.
  const hasTrail = templates.data?.find((item) => item.slug === template)?.trail ?? false;
  const [kindPicked, setKindPicked] = useState<'rooms' | 'trail' | null>(null);
  const kind: 'rooms' | 'trail' = hasTrail ? (kindPicked ?? 'trail') : 'rooms';
  const hasTrailH = templates.data?.find((item) => item.slug === template)?.trailH ?? false;
  const [dirPicked, setDirPicked] = useState<'v' | 'h'>('v');
  const dir: 'v' | 'h' = kind === 'trail' && hasTrailH ? dirPicked : 'v';
  const create = useMutation({
    mutationFn: (body: { baseWorld: string; name: string; kind: 'rooms' | 'trail'; dir: 'v' | 'h' }) => api.post<WorldDetail>('/api/admin/worlds', body),
    onSuccess: async (created) => {
      await queryClient.invalidateQueries({ queryKey: worldsKey });
      router.push(`/admin/worlds/${created.id}`);
    },
  });

  return (
    <FormDialog
      title={t('createTitle')}
      description={t('createDescription')}
      submitLabel={t('createSubmit')}
      cancelLabel={t('cancel')}
      pending={create.isPending || templates.isPending}
      error={create.isError ? errorText(create.error) : null}
      onCancel={onCancel}
      onSubmit={(data) => create.mutate({ baseWorld: template, name: String(data.get('name') ?? '').trim(), kind, dir })}
    >
      <TextField label={t('nameLabel')} name="name" required maxLength={60} autoFocus autoComplete="off" value={typed ?? tWorld(template)} onChange={(event) => setTyped(event.target.value)} />
      <fieldset>
        <legend className="mb-2 text-sm font-medium">{t('templateLabel')}</legend>
        <div role="radiogroup" className="grid grid-cols-2 gap-2 sm:grid-cols-4">
          {available.map((world) => (
            <label key={world.slug} className={`relative cursor-pointer overflow-hidden rounded-[var(--radius-control)] border-2 ${template === world.slug ? 'border-accent' : 'border-border'} focus-within:outline-2 focus-within:outline-offset-2 focus-within:outline-accent`}>
              <input type="radio" name="template" value={world.slug} checked={template === world.slug} onChange={() => setPicked(world.slug)} className="sr-only" />
              <PlanetArt world={world} size={48} className="h-[72px]" />
              <span className="block px-1 py-1.5 text-center text-xs leading-tight font-semibold">{tWorld(world.slug)}</span>
            </label>
          ))}
        </div>
      </fieldset>
      {hasTrail ? (
        <fieldset>
          <legend className="mb-2 text-sm font-medium">{t('createKind.label')}</legend>
          <div role="radiogroup" className="flex flex-wrap gap-2">
            {(['trail', 'rooms'] as const).map((value) => (
              <label key={value} className={`flex min-h-11 cursor-pointer items-center rounded-[var(--radius-control)] border-2 px-4 text-sm font-semibold focus-within:outline-2 focus-within:outline-accent ${kind === value ? 'border-accent' : 'border-border'}`}>
                <input type="radio" name="kind" value={value} checked={kind === value} onChange={() => setKindPicked(value)} className="sr-only" />
                {t(`createKind.${value}`)}
              </label>
            ))}
          </div>
        </fieldset>
      ) : null}
      {kind === 'trail' && hasTrailH ? (
        <fieldset>
          <legend className="mb-2 text-sm font-medium">{t('createDir.label')}</legend>
          <div role="radiogroup" className="flex flex-wrap gap-2">
            {(['v', 'h'] as const).map((value) => (
              <label key={value} className={`flex min-h-11 cursor-pointer items-center rounded-[var(--radius-control)] border-2 px-4 text-sm font-semibold focus-within:outline-2 focus-within:outline-accent ${dir === value ? 'border-accent' : 'border-border'}`}>
                <input type="radio" name="dir" value={value} checked={dir === value} onChange={() => setDirPicked(value)} className="sr-only" />
                {t(`createDir.${value}`)}
              </label>
            ))}
          </div>
        </fieldset>
      ) : null}
    </FormDialog>
  );
}

function ArchiveDialog({ world, onCancel, onDone }: { world: WorldSummary; onCancel: () => void; onDone: () => void | Promise<void> }) {
  const t = useTranslations('centerAdmin.worlds');
  const errorText = useWorldError();
  const archive = useMutation({ mutationFn: () => api.del<void>(`/api/admin/worlds/${world.id}`), onSuccess: onDone });
  return (
    <ConfirmDialog
      title={t('archiveTitle')}
      subtitle={world.name}
      confirmLabel={t('archiveConfirm')}
      cancelLabel={t('cancel')}
      pending={archive.isPending}
      error={archive.isError ? errorText(archive.error) : null}
      onCancel={onCancel}
      onConfirm={() => archive.mutate()}
    >
      {t('archiveBody')}
    </ConfirmDialog>
  );
}
