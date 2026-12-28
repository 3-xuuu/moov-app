'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh (mẫu Moov trong public/site, ảnh trung tâm ở bucket công khai), không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useMutation, useQueryClient } from '@tanstack/react-query';
import Link from 'next/link';
import { useTranslations } from 'next-intl';
import { useEffect, useMemo, useRef, useState } from 'react';
import { api, ApiError } from '@/shared/api/http';
import { useImageLimit } from '@/shared/api/useImageLimit';
import { Button, SECONDARY_BUTTON } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { Notice } from '@/shared/ui/Notice';
import { useLeaveGuard } from '@/shared/useLeaveGuard';
import { checkTrail, isRetiredTrailArt, MAX_PINS, MOOV_TRAIL_ART, MOOV_TRAIL_RATIO, PIN_MAX, type TrailScene, type WorldArt } from '@/shared/worldScene';
import { assetsKey, useWorldError, worldsKey, type WorldAsset, type WorldDetail } from './worldsApi';
import { moveTrailPin, addTrailPin, removeTrailPin, spreadTrailPins, tileSrc, SEAM_WARN_ABOVE } from './trailEdit';

const AUTOSAVE_MS = 900;
type Status = 'saved' | 'dirty' | 'saving' | 'error' | 'conflict';

/**
 * Trình soạn bản đồ đường mòn (Nhóm 13, T4): chọn ảnh nền (mẫu Moov hay ảnh của trung tâm), kéo các chấm bài học (thứ tự 1, 2, 3...) lên ảnh, xem chỗ nối của hai ảnh lặp. Tự lưu NHÁP
 * như trình soạn phòng; "Xuất bản" mới đổi cái học sinh thấy. Logic lưu cố ý viết lại ngắn thay vì tách khỏi `EditorBody` (cảnh phòng và cảnh đường mòn khác kiểu hoàn toàn).
 */
export function TrailEditorBody({ detail, assets, onReload }: { detail: WorldDetail; assets: readonly WorldAsset[]; onReload: () => Promise<void> }) {
  const t = useTranslations('centerAdmin.worlds');
  const tEditor = useTranslations('centerAdmin.worlds.editor');
  const tTrail = useTranslations('centerAdmin.worlds.trail');
  const limit = useImageLimit('worldTile');
  const errorText = useWorldError();
  const queryClient = useQueryClient();

  const initial = detail.scene as unknown as TrailScene;
  const [name, setName] = useState(detail.name);
  const [scene, setScene] = useState<TrailScene>(initial);
  const [selected, setSelected] = useState(0);
  const [seamView, setSeamView] = useState(false);
  const [status, setStatus] = useState<Status>('saved');
  const [saveError, setSaveError] = useState<unknown>(null);
  const [meta, setMeta] = useState({ publishedVersion: detail.publishedVersion, unpublishedChanges: detail.unpublishedChanges });
  const [publishing, setPublishing] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [publishError, setPublishError] = useState<{ message?: string; error?: unknown } | null>(null);

  const tileAssets = useMemo(() => new Set(assets.filter((a) => a.kind === 'TILE').map((a) => a.id)), [assets]);
  const check = useMemo(() => checkTrail(scene, { tileAssets, moovTrailArt: MOOV_TRAIL_ART }), [scene, tileAssets]);
  const problem = name.trim().length === 0 ? tEditor('nameEmpty') : check.ok ? null : check.error;

  const latest = useRef({ name, scene, tileAssets });
  const version = useRef(detail.draftVersion);
  const rev = useRef(0);
  const savedRev = useRef(0);
  const inflight = useRef<Promise<boolean> | null>(null);
  const timer = useRef<number | undefined>(undefined);
  const conflict = useRef(false);

  async function flush(): Promise<boolean> {
    window.clearTimeout(timer.current);
    while (inflight.current) await inflight.current;
    if (conflict.current) return false;
    if (savedRev.current === rev.current) return true;
    const target = rev.current;
    const draft = latest.current;
    const verdict = checkTrail(draft.scene, { tileAssets: draft.tileAssets, moovTrailArt: MOOV_TRAIL_ART });
    if (!verdict.ok || draft.name.trim().length === 0) return false;
    setStatus('saving');
    const request = api
      .put<WorldDetail>(`/api/admin/worlds/${detail.id}/draft`, { version: version.current, name: draft.name.trim(), scene: verdict.scene })
      .then((saved) => {
        version.current = saved.draftVersion;
        savedRev.current = target;
        setMeta({ publishedVersion: saved.publishedVersion, unpublishedChanges: saved.unpublishedChanges });
        setSaveError(null);
        return true;
      })
      .catch((error: unknown) => {
        if (error instanceof ApiError && error.code === 'WORLD_VERSION_CONFLICT') {
          conflict.current = true;
          setStatus('conflict');
        } else {
          setStatus('error');
        }
        setSaveError(error);
        return false;
      })
      .finally(() => {
        inflight.current = null;
      });
    inflight.current = request;
    if (!(await request)) return false;
    if (rev.current !== target) return flush();
    setStatus('saved');
    return true;
  }

  function edit(next: { scene?: TrailScene; name?: string }) {
    if (conflict.current) return;
    const nextScene = next.scene ?? latest.current.scene;
    const nextName = next.name ?? latest.current.name;
    if (nextScene === latest.current.scene && nextName === latest.current.name) return;
    latest.current = { ...latest.current, scene: nextScene, name: nextName };
    if (next.scene) setScene(nextScene);
    if (next.name !== undefined) setName(nextName);
    rev.current += 1;
    setStatus('dirty');
    setNotice(null);
    window.clearTimeout(timer.current);
    timer.current = window.setTimeout(() => void flush(), AUTOSAVE_MS);
  }
  useEffect(() => {
    latest.current.tileAssets = tileAssets;
  }, [tileAssets]);
  // Rời trang trong 0,9 giây sau lần sửa cuối: lưu nốt thay vì bỏ (flush tự xoá hẹn giờ).
  useEffect(() => () => void flush(), []); // eslint-disable-line react-hooks/exhaustive-deps -- flush chỉ dùng ref và setState, bản nào cũng như nhau
  useLeaveGuard(status === 'error' || status === 'conflict' || !!problem, tEditor('leaveGuard'), () => undefined);

  async function publish() {
    setPublishError(null);
    setNotice(null);
    setPublishing(true);
    try {
      if (!(await flush())) {
        setPublishError(problem ? { message: problem } : saveError ? { error: saveError } : { message: tEditor('publishNeedsSave') });
        return;
      }
      const published = await api.post<WorldDetail>(`/api/admin/worlds/${detail.id}/publish`);
      setMeta({ publishedVersion: published.publishedVersion, unpublishedChanges: published.unpublishedChanges });
      version.current = published.draftVersion;
      setNotice(tEditor('published'));
      await queryClient.invalidateQueries({ queryKey: worldsKey });
    } catch (error) {
      setPublishError({ error });
    } finally {
      setPublishing(false);
    }
  }

  const tile = scene.tile;
  const src = tileSrc(tile.art, assets);
  const ownAsset = 'asset' in tile.art ? assets.find((a) => a.id === (tile.art as { asset: string }).asset) : undefined;
  const seamScore = ownAsset?.seamScore ?? null;
  const pins = tile.pins;
  const statusText = status === 'saving' ? tEditor('saving') : status === 'dirty' ? tEditor('dirty') : status === 'error' ? tEditor('saveFailed') : status === 'conflict' ? tEditor('conflictShort') : tEditor('saved');

  const upload = useMutation({
    mutationFn: (file: File) => {
      const form = new FormData();
      form.append('file', file);
      return api.postForm<WorldAsset>(`/api/admin/worlds/assets/tile${latest.current.scene.tile.dir === 'h' ? '?dir=h' : ''}`, form);
    },
    onSuccess: async (asset) => {
      await queryClient.invalidateQueries({ queryKey: assetsKey });
      latest.current.tileAssets = new Set([...latest.current.tileAssets, asset.id]);
      pickArt({ asset: asset.id }, asset.ratioW && asset.ratioH ? [asset.ratioW, asset.ratioH] : undefined);
    },
  });
  const fileInput = useRef<HTMLInputElement>(null);
  const horizontal = scene.tile.dir === 'h';

  function pickArt(art: WorldArt, ratio?: [number, number]) {
    // Dựng từ cảnh MỚI NHẤT (ref), không từ cảnh lúc render: tải ảnh lên mất vài giây, kéo chấm trong lúc đó không được bị ghi đè.
    const current = latest.current.scene;
    const moovRatio = 'moov' in art ? MOOV_TRAIL_RATIO.get(art.moov) : undefined;
    edit({ scene: { ...current, tile: { ...current.tile, art, ratio: ratio ?? moovRatio ?? current.tile.ratio } } });
  }

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <header className="flex flex-wrap items-end gap-x-4 gap-y-3">
        <Link href="/admin/worlds" className="w-full text-sm font-medium text-accent-ink hover:underline focus-visible:outline-2 focus-visible:outline-accent sm:w-auto">
          ← {t('back')}
        </Link>
        <label className="flex min-w-[200px] flex-1 flex-col gap-1 text-[13px] font-medium">
          {tEditor('name')}
          <input value={name} maxLength={60} onChange={(event) => edit({ name: event.target.value })} className="h-11 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base font-semibold" />
        </label>
        <p role="status" aria-live="polite" className="num pb-3 text-sm text-muted">
          {statusText}
        </p>
        <Button variant="primary" onClick={publish} pending={publishing} disabled={!!problem || status === 'conflict' || (!meta.unpublishedChanges && status === 'saved' && meta.publishedVersion > 0)}>
          {tEditor('publish')}
        </Button>
      </header>

      {status === 'conflict' ? (
        <Notice tone="warning">
          <p>{tEditor('conflict')}</p>
          <Button className="mt-2" onClick={() => void onReload()}>
            {tEditor('reload')}
          </Button>
        </Notice>
      ) : null}
      {status === 'error' && saveError ? (
        <ErrorNotice
          error={saveError}
          message={
            <>
              <p>{errorText(saveError)}</p>
              <Button className="mt-2" onClick={() => void flush()}>
                {tEditor('retrySave')}
              </Button>
            </>
          }
        />
      ) : null}
      {problem ? (
        <Notice tone="warning">
          <p className="font-semibold">{tEditor('problemTitle')}</p>
          <p>{problem}</p>
        </Notice>
      ) : null}
      {publishError === null ? null : publishError.error === undefined ? <Notice tone="error">{publishError.message}</Notice> : <ErrorNotice error={publishError.error} message={errorText(publishError.error)} />}
      {notice ? <Notice tone="success">{notice}</Notice> : null}
      {meta.publishedVersion === 0 ? <p className="text-sm text-muted">{tEditor('notPublished')}</p> : null}
      <p className="text-sm text-muted">{tTrail('hint')}</p>

      <div className="grid min-w-0 gap-5 lg:grid-cols-[minmax(0,1fr)_340px]">
        <div className="min-w-0">
          {seamView ? (
            <div data-testid="trail-seam" className={`mx-auto w-full overflow-hidden rounded-[var(--radius-card)] border border-border ${horizontal ? 'flex max-w-[720px]' : 'max-w-[420px]'}`}>
              <img src={src} alt={tTrail('chapter', { n: 1 })} draggable={false} className="block w-full min-w-0" style={{ aspectRatio: `${tile.ratio[0]} / ${tile.ratio[1]}` }} />
              <div role="separator" aria-label={tTrail('seamLine')} className={horizontal ? 'w-0.5 shrink-0 bg-accent' : 'h-0.5 bg-accent'} />
              <img src={src} alt={tTrail('chapter', { n: 2 })} draggable={false} className="block w-full min-w-0" style={{ aspectRatio: `${tile.ratio[0]} / ${tile.ratio[1]}` }} />
            </div>
          ) : (
            <PinCanvas src={src} ratio={tile.ratio} pins={pins} selected={selected} onSelect={setSelected} onMove={(index, x, y) => edit({ scene: moveTrailPin(scene, index, x, y) })} label={(n) => tTrail('pinLabel', { n })} />
          )}
          <div className="mx-auto mt-3 flex max-w-[420px] flex-wrap gap-2">
            <Button onClick={() => setSeamView((v) => !v)} aria-pressed={seamView}>
              {tTrail(seamView ? 'seamPreviewOff' : 'seamPreview')}
            </Button>
          </div>
          {!seamView ? <p className="mx-auto mt-2 max-w-[420px] text-xs text-muted">{tTrail('pinHelp')}</p> : null}
          {seamScore !== null && seamScore > SEAM_WARN_ABOVE ? (
            <div className="mx-auto mt-3 max-w-[420px]">
              <Notice tone="warning">{tTrail('seamWarn', { n: seamScore })}</Notice>
            </div>
          ) : null}
        </div>

        <div className="flex min-w-0 flex-col gap-4">
          <section aria-label={tTrail('pinsTitle')} className="flex flex-col gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-4">
            <h3 className="text-sm font-semibold">{tTrail('pinsTitle')}</h3>
            <ol className="flex flex-wrap gap-2">
              {pins.map((_, index) => (
                <li key={index}>
                  <button
                    type="button"
                    aria-pressed={selected === index}
                    onClick={() => {
                      setSeamView(false);
                      setSelected(index);
                    }}
                    className={`num h-11 min-w-11 rounded-full border px-3 text-sm font-semibold focus-visible:outline-2 focus-visible:outline-accent ${selected === index ? 'border-accent bg-accent text-accent-on' : 'border-control bg-surface'}`}
                  >
                    {index + 1}
                  </button>
                </li>
              ))}
            </ol>
            <div className="flex flex-wrap gap-2">
              <Button
                onClick={() => {
                  edit({ scene: addTrailPin(scene) });
                  setSelected(pins.length);
                }}
                disabled={pins.length >= MAX_PINS}
              >
                {tTrail('addPin')}
              </Button>
              <Button
                onClick={() => {
                  edit({ scene: removeTrailPin(scene) });
                  setSelected((s) => Math.min(s, pins.length - 2));
                }}
                disabled={pins.length <= 1}
              >
                {tTrail('removePin')}
              </Button>
              <Button onClick={() => edit({ scene: spreadTrailPins(scene) })}>{tTrail('spread')}</Button>
            </div>
            {pins.length >= MAX_PINS ? <p className="text-xs text-muted">{tTrail('pinLimit', { n: MAX_PINS })}</p> : null}
            <label className="flex items-center gap-3 text-[13px] font-medium">
              {tTrail('sky')}
              <input type="color" value={tile.sky} onChange={(event) => edit({ scene: { ...scene, tile: { ...tile, sky: event.target.value } } })} className="h-10 w-14 rounded border border-control" />
            </label>
          </section>

          <section aria-label={tTrail('artTitle')} className="flex flex-col gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-4">
            <h3 className="text-sm font-semibold">{tTrail('artTitle')}</h3>
            <ul className="grid grid-cols-3 gap-2">
              {[...MOOV_TRAIL_ART].filter((id) => id.endsWith('-h') === horizontal && (!isRetiredTrailArt(id) || ('moov' in tile.art && tile.art.moov === id))).sort().map((id) => (
                <ArtTile key={id} src={tileSrc({ moov: id }, assets)} label={tTrail('moovArt')} pressed={'moov' in tile.art && tile.art.moov === id} onPick={() => pickArt({ moov: id })} />
              ))}
              {assets
                .filter((a) => a.kind === 'TILE' && fitsDir(a, horizontal))
                .map((asset, i) => (
                  <ArtTile key={asset.id} src={asset.urlSm ?? asset.url} label={tTrail('ownItem', { n: i + 1 })} pressed={'asset' in tile.art && tile.art.asset === asset.id} onPick={() => pickArt({ asset: asset.id }, asset.ratioW && asset.ratioH ? [asset.ratioW, asset.ratioH] : undefined)} />
                ))}
            </ul>
            <input
              ref={fileInput}
              type="file"
              accept="image/png,image/jpeg"
              className="sr-only"
              tabIndex={-1}
              aria-hidden="true"
              data-testid="trail-upload"
              onChange={(event) => {
                const file = event.target.files?.[0];
                event.target.value = '';
                if (file) upload.mutate(file);
              }}
            />
            <Button onClick={() => fileInput.current?.click()} pending={upload.isPending} className={SECONDARY_BUTTON}>
              {tTrail('upload')}
            </Button>
            <p className="text-xs text-muted">{tTrail('uploadHint', { size: limit.size })}</p>
            {upload.isError ? <ErrorNotice error={upload.error} message={errorText(upload.error)} /> : null}
          </section>
        </div>
      </div>
    </div>
  );
}

function ArtTile({ src, label, pressed, onPick }: { src: string; label: string; pressed: boolean; onPick: () => void }) {
  return (
    <li>
      <button
        type="button"
        aria-pressed={pressed}
        aria-label={label}
        onClick={onPick}
        className={`block aspect-[3/4] w-full overflow-hidden rounded-[var(--radius-control)] border bg-raised focus-visible:outline-2 focus-visible:outline-accent ${pressed ? 'border-accent ring-2 ring-accent' : 'border-border'}`}
      >
        <img src={src} alt="" loading="lazy" draggable={false} className="size-full object-cover" />
      </button>
    </li>
  );
}

/** Ảnh một tile kèm các chấm kéo được (Pointer Events: chuột, cảm ứng, bút) và bàn phím (mũi tên 1%, Shift 5%). */
function PinCanvas({
  src,
  ratio,
  pins,
  selected,
  onSelect,
  onMove,
  label,
}: {
  src: string;
  ratio: [number, number];
  pins: [number, number][];
  selected: number;
  onSelect: (index: number) => void;
  onMove: (index: number, x: number, y: number) => void;
  label: (n: number) => string;
}) {
  const box = useRef<HTMLDivElement>(null);
  const dragging = useRef<number | null>(null);

  function at(event: { clientX: number; clientY: number }): [number, number] {
    const rect = box.current!.getBoundingClientRect();
    return [Math.round(((event.clientX - rect.left) / rect.width) * PIN_MAX), Math.round(((event.clientY - rect.top) / rect.height) * PIN_MAX)];
  }

  return (
    <div
      ref={box}
      data-testid="trail-canvas"
      className="relative mx-auto w-full max-w-[420px] touch-none overflow-hidden rounded-[var(--radius-card)] border border-border"
      style={{ aspectRatio: `${ratio[0]} / ${ratio[1]}` }}
    >
      <img src={src} alt="" draggable={false} className="absolute inset-0 size-full select-none" />
      {pins.map(([x, y], index) => (
        <button
          key={index}
          type="button"
          aria-label={label(index + 1)}
          aria-pressed={selected === index}
          onPointerDown={(event) => {
            event.currentTarget.focus();
            event.currentTarget.setPointerCapture(event.pointerId);
            dragging.current = index;
            onSelect(index);
          }}
          onPointerMove={(event) => {
            if (dragging.current !== index) return;
            const [nx, ny] = at(event);
            onMove(index, nx, ny);
          }}
          onPointerUp={() => {
            dragging.current = null;
          }}
          onPointerCancel={() => {
            dragging.current = null;
          }}
          onKeyDown={(event) => {
            const step = event.shiftKey ? 50 : 10;
            const delta: Record<string, [number, number]> = { ArrowLeft: [-step, 0], ArrowRight: [step, 0], ArrowUp: [0, -step], ArrowDown: [0, step] };
            const d = delta[event.key];
            if (!d) return;
            event.preventDefault();
            onMove(index, x + d[0], y + d[1]);
          }}
          style={{ left: `${x / 10}%`, top: `${y / 10}%` }}
          className={`num absolute flex size-11 -translate-x-1/2 -translate-y-1/2 cursor-grab items-center justify-center rounded-full border-2 text-sm font-bold shadow-md focus-visible:outline-4 focus-visible:outline-offset-2 focus-visible:outline-accent ${selected === index ? 'z-10 border-white bg-accent text-accent-on' : 'border-accent bg-white text-accent-ink'}`}
        >
          {index + 1}
        </button>
      ))}
    </div>
  );
}

/** Ảnh tự tải lên dùng được cho hướng đang chọn không (cùng luật tỉ lệ với `checkTrail`: chiều dài so với chiều ngang của đường). */
function fitsDir(asset: WorldAsset, horizontal: boolean): boolean {
  const w = asset.ratioW ?? 0;
  const h = asset.ratioH ?? 0;
  const along = horizontal ? w : h;
  const across = horizontal ? h : w;
  return along * 100 >= across * 80 && along * 100 <= across * 160;
}
