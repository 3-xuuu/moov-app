'use client';

import { useQuery, useQueryClient } from '@tanstack/react-query';
import Link from 'next/link';
import { useTranslations } from 'next-intl';
import { useEffect, useMemo, useRef, useState } from 'react';
import { useFitScale } from '@/features/student/ui/map/rooms/useFitScale';
import { api, ApiError } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { SECONDARY_BUTTON } from '@/shared/ui/Button';
import { useLeaveGuard } from '@/shared/useLeaveGuard';
import { checkScene, isTrailScene, MAX_NAME, ROOM_W, type WorldArt, type WorldRoom, type WorldScene } from '@/shared/worldScene';
import { ArtPicker } from './ArtPicker';
import { TrailEditorBody } from './TrailEditor';
import { ObjectProperties } from './ObjectProperties';
import { RoomCanvasEditor } from './RoomCanvasEditor';
import { RoomList } from './RoomList';
import {
  addObject,
  addRoom,
  addSlot,
  canAddObject,
  canAddRoom,
  duplicateObject,
  moveTo,
  patchObject,
  patchRoom,
  positionOf,
  removeObject,
  removeRoom,
  removeSlot,
  reorderRooms,
  swapSlots,
  toRoomSpec,
  type Selection,
} from './sceneEdit';
import { useWorldAssets, useWorldError, worldKey, worldsKey, type WorldAsset, type WorldDetail } from './worldsApi';

/** Chờ sau lần sửa cuối rồi mới lưu: kéo một đồ vật là hàng chục lần sửa, chỉ một lần gửi. */
const AUTOSAVE_MS = 900;

type Status = 'saved' | 'dirty' | 'saving' | 'error' | 'conflict';
type Picker = { target: 'roomArt' } | { target: 'newObject' } | { target: 'objectArt'; index: number } | null;

/**
 * Trình soạn thế giới riêng (W4): chọn phòng ở cột trái, sửa trên canvas ở giữa (kéo chỗ đặt bài, rương, đồ vật), thuộc tính ở cột phải. Tự lưu NHÁP; "Xuất bản thế giới" mới đổi cái học sinh thấy.
 * Bản bên ngoài chỉ tải; `EditorBody` giữ cảnh đang sửa (khoá theo lần tải, nên "Tải bản mới" sau xung đột dựng lại từ đầu).
 */
export function WorldEditorScreen({ id }: { id: string }) {
  const t = useTranslations('centerAdmin.worlds');
  const tCommon = useTranslations('common');
  const errorText = useWorldError();
  const [reload, setReload] = useState(0);
  const world = useQuery({
    queryKey: worldKey(id),
    queryFn: () => api.get<WorldDetail>(`/api/admin/worlds/${id}`),
    staleTime: 0,
    // Cảnh đang sửa nằm ở state của EditorBody; tải lại khi quay lại cửa sổ chỉ làm lệch bản.
    refetchOnWindowFocus: false,
  });
  const assets = useWorldAssets();

  if (world.isPending || assets.isPending) return <p role="status" className="text-sm text-muted">{tCommon('loading')}</p>;
  if (world.isError || assets.isError) {
    const error = world.error ?? assets.error;
    return (
      <div className="flex flex-col items-start gap-3">
        <LoadError error={error} message={errorText(error)} onRetry={() => (world.isError ? world.refetch() : assets.refetch())} />
        <Link href="/admin/worlds" className={`inline-flex h-10 items-center rounded-[var(--radius-control)] px-4 text-sm font-medium ${SECONDARY_BUTTON}`}>
            {t('back')}
          </Link>
      </div>
    );
  }

  if (isTrailScene(world.data.scene)) {
    return <TrailEditorBody key={`${world.data.id}-${reload}`} detail={world.data} assets={assets.data} onReload={async () => { await world.refetch(); setReload((n) => n + 1); }} />;
  }

  return (
    <EditorBody
      key={`${world.data.id}-${reload}`}
      detail={world.data}
      assets={assets.data}
      onReload={async () => {
        await world.refetch();
        setReload((n) => n + 1);
      }}
    />
  );
}

function EditorBody({ detail, assets, onReload }: { detail: WorldDetail; assets: readonly WorldAsset[]; onReload: () => Promise<void> }) {
  const t = useTranslations('centerAdmin.worlds');
  const tEditor = useTranslations('centerAdmin.worlds.editor');
  const errorText = useWorldError();
  const queryClient = useQueryClient();

  const [name, setName] = useState(detail.name);
  const [scene, setScene] = useState<WorldScene>(detail.scene);
  const [roomIndex, setRoomIndex] = useState(0);
  const [selection, setSelection] = useState<Selection | null>(null);
  const [preview, setPreview] = useState(false);
  const [picker, setPicker] = useState<Picker>(null);
  const [removing, setRemoving] = useState<number | null>(null);
  // Điện thoại: danh sách phòng thu gọn (8 phòng đẩy canvas ra khỏi màn hình); máy tính luôn hiện.
  const [roomsOpen, setRoomsOpen] = useState(false);
  const [status, setStatus] = useState<Status>('saved');
  const [saveError, setSaveError] = useState<unknown>(null);
  const [meta, setMeta] = useState({ draftVersion: detail.draftVersion, publishedVersion: detail.publishedVersion, unpublishedChanges: detail.unpublishedChanges });
  const [publishing, setPublishing] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [publishError, setPublishError] = useState<{ message?: string; error?: unknown } | null>(null);
  const [canvasRef, scale] = useFitScale<HTMLDivElement>(ROOM_W, 1.25);

  const assetMap = useMemo(() => new Map(assets.map((asset) => [asset.id, asset])), [assets]);
  const assetSets = useMemo(
    () => ({
      roomAssets: new Set(assets.filter((a) => a.kind === 'ROOM').map((a) => a.id)),
      stickerAssets: new Set(assets.filter((a) => a.kind === 'STICKER').map((a) => a.id)),
    }),
    [assets],
  );

  // Luật cảnh là bản sao của api: lỗi hiện ngay cạnh canvas thay vì chờ api từ chối, và cảnh sai không bao giờ được gửi đi.
  const sceneCheck = useMemo(() => checkScene(scene, { baseWorld: detail.baseWorld, maxRooms: detail.maxRooms, ...assetSets }), [scene, detail.baseWorld, detail.maxRooms, assetSets]);
  const nameProblem = name.trim().length === 0 ? tEditor('nameEmpty') : null;
  const problem = nameProblem ?? (sceneCheck.ok ? null : sceneCheck.error);

  // Cái lưu dùng bản mới nhất qua ref (hàm lưu chạy ở timer, state trong closure sẽ cũ).
  const latest = useRef({ name, scene, assetSets, baseWorld: detail.baseWorld, maxRooms: detail.maxRooms });
  const version = useRef(detail.draftVersion);
  const rev = useRef(0);
  const savedRev = useRef(0);
  const inflight = useRef<Promise<boolean> | null>(null);
  const timer = useRef<number | undefined>(undefined);
  const conflict = useRef(false);

  async function flush(): Promise<boolean> {
    window.clearTimeout(timer.current);
    // Một lần lưu một lúc: lần sau dùng số version của lần trước trả về.
    while (inflight.current) await inflight.current;
    if (conflict.current) return false;
    if (savedRev.current === rev.current) return true;
    const target = rev.current;
    const { name: draftName, scene: draftScene, assetSets: sets, baseWorld, maxRooms } = latest.current;
    const check = checkScene(draftScene, { baseWorld, maxRooms, ...sets });
    if (!check.ok || draftName.trim().length === 0) return false;
    setStatus('saving');
    const request = api
      .put<WorldDetail>(`/api/admin/worlds/${detail.id}/draft`, { version: version.current, name: draftName.trim(), scene: check.scene })
      .then((saved) => {
        version.current = saved.draftVersion;
        savedRev.current = target;
        setMeta({ draftVersion: saved.draftVersion, publishedVersion: saved.publishedVersion, unpublishedChanges: saved.unpublishedChanges });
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
    const ok = await request;
    if (!ok) return false;
    // Sửa thêm trong lúc đang gửi: gửi nốt.
    if (rev.current !== target) return flush();
    setStatus('saved');
    return true;
  }

  /** Mọi lần sửa đi qua đây: cập nhật state và ref, đánh dấu chưa lưu, hẹn lưu. */
  function edit(next: { scene?: WorldScene; name?: string }) {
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
  // Danh sách ảnh có thể đổi (vừa tải ảnh lên): lần lưu sau kiểm theo danh sách mới nhất.
  useEffect(() => {
    latest.current.assetSets = assetSets;
  }, [assetSets]);

  // Chỉ chặn rời trang khi có thay đổi mà tự lưu KHÔNG làm được (lỗi, xung đột, cảnh sai): tự lưu bình thường xong trong chưa đầy một giây, còn guard bật tắt theo mỗi lần sửa sẽ chất
  // mỗi lần một mục lịch sử rác (xem `useLeaveGuard`), làm nút Back không dùng được.
  useLeaveGuard(status === 'error' || status === 'conflict' || !!problem, tEditor('leaveGuard'), () => undefined);

  const room: WorldRoom = scene.rooms[roomIndex] ?? scene.rooms[0];
  const spec = useMemo(() => toRoomSpec(room, assetMap), [room, assetMap]);
  const object = selection?.kind === 'object' ? room.objects[selection.index] : undefined;

  const editScene = (next: WorldScene) => edit({ scene: next });

  function nudge(target: Selection, dx: number, dy: number) {
    const position = positionOf(scene, roomIndex, target);
    if (position) editScene(moveTo(scene, roomIndex, target, position[0] + dx, position[1] + dy));
  }

  function removeSelected() {
    if (!selection || preview) return;
    if (selection.kind === 'object') {
      editScene(removeObject(scene, roomIndex, selection.index));
      setSelection(null);
    } else if (selection.kind === 'slot' && room.slots.length > 1) {
      editScene(removeSlot(scene, roomIndex, selection.index));
      setSelection(null);
    }
  }

  function pickArt(art: WorldArt) {
    if (!picker) return;
    if (picker.target === 'roomArt') editScene(patchRoom(scene, roomIndex, { art }));
    else if (picker.target === 'objectArt') editScene(patchObject(scene, roomIndex, picker.index, { art }));
    else {
      const added = addObject(scene, roomIndex, art);
      if (added.index >= 0) {
        editScene(added.scene);
        setSelection({ kind: 'object', index: added.index });
      }
    }
    setPicker(null);
  }

  async function publish() {
    setPublishError(null);
    setNotice(null);
    setPublishing(true);
    try {
      // Lưu nốt nháp trước: xuất bản bản cũ hơn cái đang thấy trên màn hình là bất ngờ.
      if (!(await flush())) {
        setPublishError(problem ? { message: problem } : saveError ? { error: saveError } : { message: tEditor('publishNeedsSave') });
        return;
      }
      const published = await api.post<WorldDetail>(`/api/admin/worlds/${detail.id}/publish`);
      setMeta({ draftVersion: published.draftVersion, publishedVersion: published.publishedVersion, unpublishedChanges: published.unpublishedChanges });
      version.current = published.draftVersion;
      setNotice(tEditor('published'));
      await queryClient.invalidateQueries({ queryKey: worldsKey });
    } catch (error) {
      setPublishError({ error });
    } finally {
      setPublishing(false);
    }
  }

  const statusText =
    status === 'saving' ? tEditor('saving') : status === 'dirty' ? tEditor('dirty') : status === 'error' ? tEditor('saveFailed') : status === 'conflict' ? tEditor('conflictShort') : tEditor('saved');

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <header className="flex flex-wrap items-end gap-x-4 gap-y-3">
        <Link href="/admin/worlds" className="w-full text-sm font-medium text-accent-ink hover:underline focus-visible:outline-2 focus-visible:outline-accent sm:w-auto">
          ← {t('back')}
        </Link>
        <label className="flex min-w-[200px] flex-1 flex-col gap-1 text-[13px] font-medium">
          {tEditor('name')}
          <input
            value={name}
            maxLength={60}
            onChange={(event) => edit({ name: event.target.value })}
            className="h-11 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base font-semibold"
          />
        </label>
        <p role="status" aria-live="polite" className="num pb-3 text-sm text-muted">
          {statusText}
        </p>
        <Button onClick={() => setPreview((value) => !value)} aria-pressed={preview}>
          {tEditor(preview ? 'edit' : 'preview')}
        </Button>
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

      <div className="grid min-w-0 gap-5 lg:grid-cols-[220px_minmax(0,1fr)_340px]">
        <div className="min-w-0">
          <button
            type="button"
            aria-expanded={roomsOpen}
            aria-controls="world-room-list"
            onClick={() => setRoomsOpen((open) => !open)}
            className="flex min-h-11 w-full items-center justify-between rounded-[var(--radius-control)] border border-control bg-surface px-3 text-sm font-medium focus-visible:outline-2 focus-visible:outline-accent lg:hidden"
          >
            <span className="truncate">{tEditor('rooms')}: {room.name || tEditor('roomDefault', { n: roomIndex + 1 })}</span>
            <span aria-hidden="true">{roomsOpen ? '▴' : '▾'}</span>
          </button>
          <div id="world-room-list" className={`${roomsOpen ? 'mt-2 block' : 'hidden'} lg:block`}>
          <RoomList
            rooms={scene.rooms}
            current={roomIndex}
            canAdd={canAddRoom(scene, detail.maxRooms)}
            onSelect={(index) => {
              setRoomIndex(index);
            setRoomsOpen(false);
              setSelection(null);
              setPicker(null);
            }}
            onReorder={(ids) => {
              const currentId = room.id;
              const next = reorderRooms(scene, ids);
              editScene(next);
              setRoomIndex(Math.max(0, next.rooms.findIndex((r) => r.id === currentId)));
            }}
            onAdd={() => {
              editScene(addRoom(scene, roomIndex));
              setRoomIndex(roomIndex + 1);
              setSelection(null);
            }}
            onRemove={(index) => setRemoving(index)}
          />
          </div>
        </div>

        <div
          className="min-w-0"
          onKeyDown={(event) => {
            if (event.key === 'Delete' || event.key === 'Backspace') {
              event.preventDefault();
              removeSelected();
            }
          }}
        >
          <div ref={canvasRef} data-testid="room-canvas" className="mx-auto w-full max-w-[450px] overflow-hidden rounded-[var(--radius-card)] border border-border shadow-sm">
            <RoomCanvasEditor
              spec={spec}
              scale={scale}
              selection={selection}
              preview={preview}
              onSelect={setSelection}
              onMove={(target, x, y) => editScene(moveTo(scene, roomIndex, target, x, y))}
              onNudge={nudge}
            />
          </div>
          {!preview ? <p className="mx-auto mt-2 max-w-[450px] text-xs text-muted">{tEditor('canvasHint')}</p> : null}
        </div>

        {preview ? (
          <p className="text-sm text-muted">{tEditor('previewHint')}</p>
        ) : (
          <div className="flex min-w-0 flex-col gap-4">
            {picker ? (
              <ArtPicker
                kind={picker.target === 'roomArt' ? 'ROOM' : 'STICKER'}
                current={picker.target === 'roomArt' ? room.art : picker.target === 'objectArt' ? room.objects[picker.index]?.art : undefined}
                assets={assets}
                onPick={pickArt}
                onClose={() => setPicker(null)}
              />
            ) : null}

            {object && selection ? (
              <ObjectProperties
                object={object}
                scene={scene}
                roomIndex={roomIndex}
                objectIndex={selection.index}
                baseWorld={detail.baseWorld}
                canDuplicate={canAddObject(scene, roomIndex)}
                onChange={(patch) => editScene(patchObject(scene, roomIndex, selection.index, patch))}
                onChangeArt={() => setPicker({ target: 'objectArt', index: selection.index })}
                onDuplicate={() => {
                  const copy = duplicateObject(scene, roomIndex, selection.index);
                  if (copy.index >= 0) {
                    editScene(copy.scene);
                    setSelection({ kind: 'object', index: copy.index });
                  }
                }}
                onRemove={removeSelected}
              />
            ) : null}

            <section aria-label={tEditor('roomSection')} className="flex flex-col gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-4">
              <h3 className="text-sm font-semibold">{tEditor('roomSection')}</h3>
              <label className="flex flex-col gap-1 text-[13px] font-medium">
                {tEditor('roomName')}
                <input
                  value={room.name ?? ''}
                  maxLength={MAX_NAME}
                  placeholder={tEditor('roomDefault', { n: roomIndex + 1 })}
                  onChange={(event) => editScene(patchRoom(scene, roomIndex, { name: event.target.value }))}
                  className="h-11 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-sm font-normal"
                />
              </label>
              <div className="flex flex-wrap gap-2">
                <Button onClick={() => setPicker({ target: 'roomArt' })}>{tEditor('changeRoomArt')}</Button>
                <Button onClick={() => setPicker({ target: 'newObject' })} disabled={!canAddObject(scene, roomIndex)}>
                  {tEditor('addObject')}
                </Button>
              </div>
              {!canAddObject(scene, roomIndex) ? <p className="text-xs text-muted">{tEditor('objectLimit')}</p> : null}
              <fieldset className="flex items-center gap-3">
                <legend className="mb-1 text-[13px] font-medium">{tEditor('sky')}</legend>
                {room.sky.map((color, i) => (
                  <input
                    key={i}
                    type="color"
                    value={color.toLowerCase()}
                    aria-label={tEditor('skyColor', { n: i + 1 })}
                    onChange={(event) => editScene(patchRoom(scene, roomIndex, { sky: room.sky.map((c, j) => (j === i ? event.target.value : c)) as WorldRoom['sky'] }))}
                    className="h-11 w-14 cursor-pointer rounded-[var(--radius-control)] border border-control bg-surface p-1"
                  />
                ))}
              </fieldset>
            </section>

            <section aria-label={tEditor('slotsSection')} className="flex flex-col gap-2 rounded-[var(--radius-card)] border border-border bg-surface p-4">
              <h3 className="text-sm font-semibold">{tEditor('slotsSection')}</h3>
              <p className="text-xs text-muted">{tEditor('slotsHint')}</p>
              <ol className="flex flex-col gap-1.5">
                {room.slots.map((_, i) => (
                  <li key={i} className={`flex items-center gap-1 rounded-[var(--radius-control)] border px-2 ${selection?.kind === 'slot' && selection.index === i ? 'border-accent bg-accent-soft' : 'border-border'}`}>
                    <button type="button" onClick={() => setSelection({ kind: 'slot', index: i })} className="min-h-11 flex-1 text-left text-sm font-medium focus-visible:outline-2 focus-visible:outline-accent">
                      {tEditor('slotLabel', { n: i + 1 })}
                    </button>
                    <SmallButton label={tEditor('slotUp', { n: i + 1 })} disabled={i === 0} onClick={() => { editScene(swapSlots(scene, roomIndex, i, i - 1)); setSelection({ kind: 'slot', index: i - 1 }); }}>↑</SmallButton>
                    <SmallButton label={tEditor('slotDown', { n: i + 1 })} disabled={i === room.slots.length - 1} onClick={() => { editScene(swapSlots(scene, roomIndex, i, i + 1)); setSelection({ kind: 'slot', index: i + 1 }); }}>↓</SmallButton>
                    <SmallButton label={tEditor('slotRemove', { n: i + 1 })} disabled={room.slots.length <= 1} onClick={() => { editScene(removeSlot(scene, roomIndex, i)); setSelection(null); }}>×</SmallButton>
                  </li>
                ))}
              </ol>
              <Button onClick={() => editScene(addSlot(scene, roomIndex))} disabled={room.slots.length >= 6}>
                {tEditor('addSlot')}
              </Button>
            </section>
          </div>
        )}
      </div>

      {removing !== null ? (
        <ConfirmDialog
          title={tEditor('removeRoomTitle')}
          subtitle={scene.rooms[removing]?.name || tEditor('roomDefault', { n: removing + 1 })}
          confirmLabel={tEditor('removeRoomConfirm')}
          cancelLabel={tEditor('cancel')}
          pending={false}
          onCancel={() => setRemoving(null)}
          onConfirm={() => {
            const next = removeRoom(scene, removing);
            editScene(next);
            setRoomIndex(Math.max(0, Math.min(roomIndex > removing ? roomIndex - 1 : roomIndex, next.rooms.length - 1)));
            setSelection(null);
            setRemoving(null);
          }}
        >
          {tEditor('removeRoomBody')}
        </ConfirmDialog>
      ) : null}
    </div>
  );
}

function SmallButton({ label, disabled, onClick, children }: { label: string; disabled?: boolean; onClick: () => void; children: React.ReactNode }) {
  return (
    <button
      type="button"
      aria-label={label}
      disabled={disabled}
      onClick={onClick}
      className="inline-flex size-9 flex-none items-center justify-center rounded-[var(--radius-control)] text-muted hover:bg-raised disabled:opacity-30 focus-visible:outline-2 focus-visible:outline-accent"
    >
      <span aria-hidden="true">{children}</span>
    </button>
  );
}
