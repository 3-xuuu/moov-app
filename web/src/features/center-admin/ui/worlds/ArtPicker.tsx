'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh (mẫu Moov trong public/site, ảnh trung tâm ở bucket công khai), không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useRef } from 'react';
import { api } from '@/shared/api/http';
import { useImageLimit } from '@/shared/api/useImageLimit';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { MOOV_OBJECT_ART, MOOV_ROOM_ART, type WorldArt } from '@/shared/worldScene';
import { Button } from '@/shared/ui/Button';
import { assetsKey, useWorldError, type WorldAsset, type WorldAssetKind } from './worldsApi';

const sameArt = (a: WorldArt | undefined, b: WorldArt) => !!a && JSON.stringify(a) === JSON.stringify(b);

/**
 * Chọn ảnh cho phòng (`ROOM`) hay hình dán (`STICKER`): ảnh có sẵn của Moov (lấy từ các mẫu), ảnh trung tâm đã tải lên, hoặc tải ảnh mới (`POST /api/admin/worlds/assets/{room|sticker}`; api cắt phòng về 2:3 và
 * thu hình dán còn 256px). Ảnh tải lên nằm ở địa chỉ công khai, nên có lời nhắc không dùng ảnh có học sinh.
 */
export function ArtPicker({
  kind,
  current,
  assets,
  onPick,
  onClose,
}: {
  kind: WorldAssetKind;
  current?: WorldArt;
  assets: readonly WorldAsset[];
  onPick: (art: WorldArt) => void;
  onClose: () => void;
}) {
  const t = useTranslations('centerAdmin.worlds.art');
  const errorText = useWorldError();
  const queryClient = useQueryClient();
  const input = useRef<HTMLInputElement>(null);
  const room = kind === 'ROOM';
  const limit = useImageLimit(room ? 'worldRoom' : 'worldSticker');
  const moov = [...(room ? MOOV_ROOM_ART : MOOV_OBJECT_ART)].sort();
  const own = assets.filter((asset) => asset.kind === kind);

  const upload = useMutation({
    mutationFn: (file: File) => {
      const form = new FormData();
      form.append('file', file);
      return api.postForm<WorldAsset>(`/api/admin/worlds/assets/${room ? 'room' : 'sticker'}`, form);
    },
    onSuccess: async (asset) => {
      await queryClient.invalidateQueries({ queryKey: assetsKey });
      onPick({ asset: asset.id });
    },
  });

  const thumb = (art: WorldArt): string => {
    if ('moov' in art) return room ? `/site/rooms/${art.moov}-sm.webp` : `/site/${art.moov}.webp`;
    const asset = assets.find((a) => a.id === art.asset);
    return asset ? (room ? (asset.urlSm ?? asset.url) : asset.url) : '';
  };

  const tile = (art: WorldArt, key: string, label: string) => (
    <li key={key}>
      <button
        type="button"
        aria-pressed={sameArt(current, art)}
        aria-label={label}
        onClick={() => onPick(art)}
        className={`block w-full overflow-hidden rounded-[var(--radius-control)] border bg-raised focus-visible:outline-2 focus-visible:outline-accent ${sameArt(current, art) ? 'border-accent ring-2 ring-accent' : 'border-border hover:border-control'} ${room ? 'aspect-[2/3]' : 'aspect-square p-1'}`}
      >
        <img src={thumb(art)} alt="" loading="lazy" draggable={false} className={`size-full ${room ? 'object-cover' : 'object-contain'}`} />
      </button>
    </li>
  );

  return (
    <section aria-label={t(room ? 'roomTitle' : 'stickerTitle')} className="rounded-[var(--radius-card)] border border-border bg-surface p-4">
      <div className="flex items-start justify-between gap-3">
        <h3 className="text-sm font-semibold">{t(room ? 'roomTitle' : 'stickerTitle')}</h3>
        <Button variant="ghost" onClick={onClose} className="-my-2 -mr-2 h-9 px-3">
          {t('close')}
        </Button>
      </div>

      <div className="mt-3">
        <input
          ref={input}
          type="file"
          accept="image/png,image/jpeg"
          className="sr-only"
          tabIndex={-1}
          aria-hidden="true"
          onChange={(event) => {
            const file = event.target.files?.[0];
            event.target.value = '';
            if (file) upload.mutate(file);
          }}
        />
        <Button onClick={() => input.current?.click()} pending={upload.isPending}>
          {t('upload')}
        </Button>
        <p className="mt-2 text-xs text-muted">{t(room ? 'roomHint' : 'stickerHint', { size: limit.size })}</p>
        <p className="mt-1 text-xs font-medium text-pill-warning-ink">{t('privacy')}</p>
        {upload.isError ? (
          <div className="mt-2">
            <ErrorNotice error={upload.error} message={errorText(upload.error)} />
          </div>
        ) : null}
      </div>

      {own.length > 0 ? (
        <>
          <h4 className="mt-4 mb-2 text-xs font-semibold tracking-wide text-muted uppercase">{t('own')}</h4>
          <ul className={`grid gap-2 ${room ? 'grid-cols-4' : 'grid-cols-5'}`}>{own.map((asset, i) => tile({ asset: asset.id }, asset.id, t('ownItem', { n: i + 1 })))}</ul>
        </>
      ) : null}

      <h4 className="mt-4 mb-2 text-xs font-semibold tracking-wide text-muted uppercase">{t('moov')}</h4>
      <ul className={`grid max-h-[320px] gap-2 overflow-y-auto pr-1 ${room ? 'grid-cols-4' : 'grid-cols-5'}`}>{moov.map((id) => tile({ moov: id }, id, id))}</ul>
    </section>
  );
}
