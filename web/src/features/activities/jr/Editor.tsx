'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useId, useRef, useState } from 'react';
import { useTranslations } from 'next-intl';
import { api, ApiError, apiBytes } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { BlocksEditor, Checkbox, ExplanationField, TextInput } from '../editor/fields';
import { GuideEditor } from '../editor/GuideEditor';
import type { EditorProps } from '../editor/model';
import { JrFrame, type JrPhase } from './JrFrame';
import { JrLicense } from './JrLicense';
import type { JrHost } from './jrHost';
import { exportBytes, importProject, type JrState } from './jrProject';
import { JR_OPCODES } from './opcodes';
import { useJrDevice } from './Player';

type MediaPage = components['schemas']['PageResponseMediaView'];
type Media = components['schemas']['MediaView'];

const toggle = (list: string[], value: string, on: boolean): string[] => (on ? (list.includes(value) ? list : [...list, value]) : list.filter((item) => item !== value));

/** Câu báo của lỗi: câu cụ thể của api (đã theo ngôn ngữ) hay câu tự đặt ở đây; lỗi mạng (`NETWORK`, chữ tiếng Anh của `http.ts`) và lỗi khác về câu chung. */
function errorText(error: unknown, fallback: string): string {
  return error instanceof ApiError && error.code !== 'NETWORK' && error.message ? error.message : fallback;
}

/** Tên file của dự án mẫu soạn ở Studio: có ngày giờ để phân biệt các bản trong Thư viện và ô chọn. */
function starterName(now: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `du-an-mau-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}.json`;
}

/** Tải file "moov-jr v1" lên thư viện (api `JrInspector` kiểm; lỗi trả câu cụ thể). */
async function uploadStarter(file: File): Promise<Media> {
  const form = new FormData();
  form.append('file', file);
  return api.postForm<Media>('/api/admin/media/jr-projects', form);
}

/**
 * Soạn dự án mẫu ngay trong Studio, bằng chính trình soạn của học sinh (`JrFrame`, chế độ `edit`). Khác Sân khấu Khối: không có công cụ ngoài nào làm ra file "moov-jr v1", nên đây là cách
 * chính để có dự án mẫu. Mở từ dự án mẫu đang chọn (api `GET /api/admin/media/{id}/file`) hay trang trống; "Lưu làm dự án mẫu" lấy dự án từ khung (`flush`), tải lên thành media MỚI
 * (`JR_PROJECT`) rồi chọn nó: media cũ giữ nguyên (bài khác có thể đang dùng), giáo viên xoá ở Thư viện nếu không cần. Nút nhà của trình soạn cũng là lưu. Mở dự án mẫu có sẵn mà
 * không sửa gì thì lưu chỉ đóng hộp (không tạo bản trùng). Dự án mẫu không mở được (file đã mất) thì cho bắt đầu từ trang trống.
 * Esc: hỏi trước khi bỏ thay đổi. Chrome có thể đóng `<dialog>` không hỏi (Esc lần hai không có thao tác người dùng ở giữa: `cancel` không chặn được), nên `onClose` của hộp mở lại
 * và hỏi lần nữa; hộp không gọi `close()` khi gỡ (React dev chạy effect hai lần, sự kiện `close` sẽ đóng hộp ngay khi vừa mở).
 */
function StarterComposer({ starterId, onSaved, onClose }: { starterId: string; onSaved: (id: string) => void; onClose: () => void }) {
  const t = useTranslations('centerAdmin.activityEditor.jr');
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const host = useRef<JrHost | null>(null);
  const changed = useRef(false);
  const [phase, setPhase] = useState<JrPhase>('loading');
  const [attempt, setAttempt] = useState(0);
  // Bỏ dự án mẫu không mở được, bắt đầu từ trang trống (ref: `load` của JrFrame đọc qua ref, đổi state chỉ để dựng lại khung).
  const [blank, setBlank] = useState(false);
  const blankRef = useRef(false);
  const queryClient = useQueryClient();

  useEffect(() => {
    const dialog = ref.current;
    if (dialog && !dialog.open) dialog.showModal();
  }, []);

  const load = useCallback(
    async (cancelled: () => boolean): Promise<JrState | null> => {
      if (!starterId || blankRef.current) return null;
      const { data } = await apiBytes(`/api/admin/media/${starterId}/file`);
      if (cancelled()) return null;
      const state = importProject(data);
      if (!state) throw new Error('JR_PROJECT_UNREADABLE');
      return state;
    },
    [starterId],
  );
  const fromStarter = Boolean(starterId) && !blank;

  const save = useMutation({
    mutationFn: async (): Promise<Media | null> => {
      if (!host.current) throw new ApiError(0, 'JR_NOT_READY', t('notReady'));
      const state = await host.current.flush();
      // Mở dự án mẫu có sẵn mà không sửa: không tạo bản trùng trong Thư viện (trang trống thì vẫn lưu: nhân vật mặc định cũng là một dự án mẫu).
      if (fromStarter && !changed.current) return null;
      const bytes = state ? exportBytes(state) : null;
      if (!bytes) throw new ApiError(0, 'JR_PROJECT_EMPTY', t('composerEmpty'));
      return uploadStarter(new File([bytes], starterName(new Date()), { type: 'application/octet-stream' }));
    },
    onSuccess: async (media) => {
      changed.current = false;
      if (media) {
        await queryClient.invalidateQueries({ queryKey: ['admin', 'media'] });
        onSaved(media.id ?? '');
      }
      onClose();
    },
  });

  const cancel = () => {
    if (save.isPending) return;
    if (changed.current && !window.confirm(t('composerDiscard'))) return;
    onClose();
  };

  /** Hộp bị đóng ngoài ý (Esc không chặn được): còn thay đổi mà giáo viên chưa đồng ý bỏ thì mở lại. */
  const closed = () => {
    if (save.isPending || (changed.current && !window.confirm(t('composerDiscard')))) {
      ref.current?.showModal();
      return;
    }
    onClose();
  };

  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      onCancel={(event) => {
        event.preventDefault();
        cancel();
      }}
      onClose={closed}
      className="m-auto max-h-[96dvh] w-[min(96vw,1060px)] overflow-y-auto rounded-[var(--radius-card)] border border-border bg-surface p-0 text-ink shadow-xl backdrop:bg-[rgba(11,22,52,0.5)]"
    >
      <div className="flex flex-col gap-3 p-4">
        <div className="flex flex-wrap items-start gap-3">
          <div className="min-w-0 flex-1">
            <h2 id={titleId} className="text-base font-semibold">{t('composerTitle')}</h2>
            <p className="text-xs text-muted">{t('composerHint')}</p>
          </div>
          <Button onClick={cancel} disabled={save.isPending}>{t('composerCancel')}</Button>
          <Button variant="primary" pending={save.isPending} disabled={phase !== 'ready'} onClick={() => save.mutate()}>
            {t('composerSave')}
          </Button>
        </div>
        {save.isError ? <ErrorNotice error={save.error} message={errorText(save.error, t('uploadFailed'))} /> : null}
        <JrFrame
          mode="edit"
          load={load}
          hostRef={host}
          reloadKey={attempt}
          onPhase={setPhase}
          handlers={{
            onChanged: () => {
              changed.current = true;
            },
            onExit: () => {
              if (!save.isPending) save.mutate();
            },
          }}
        />
        <JrLicense />
        {phase === 'failed' ? (
          <div role="alert" className="flex flex-wrap items-center gap-3 text-sm">
            <span className="text-negative">{t('composerFailed')}</span>
            <Button onClick={() => setAttempt((n) => n + 1)}>{t('retry')}</Button>
            {fromStarter ? (
              <Button
                onClick={() => {
                  blankRef.current = true;
                  setBlank(true);
                  setAttempt((n) => n + 1);
                }}
              >
                {t('composerBlank')}
              </Button>
            ) : null}
          </div>
        ) : null}
      </div>
    </dialog>
  );
}

/** Dự án mẫu của bài: chọn từ thư viện (media `JR_PROJECT`), soạn ở Studio, hay tải file "moov-jr v1" lên (ví dụ file bài làm của một em tải về ở mục Bài làm). */
function StarterPicker({ value, onChange }: { value: string; onChange: (id: string) => void }) {
  const t = useTranslations('centerAdmin.activityEditor.jr');
  const id = useId();
  const input = useRef<HTMLInputElement>(null);
  const wide = useJrDevice() === 'edit';
  const [composing, setComposing] = useState(false);
  const queryClient = useQueryClient();
  const projects = useQuery({ queryKey: ['admin', 'media', 'picker', 'JR_PROJECT'], queryFn: () => api.get<MediaPage>('/api/admin/media', { kind: 'JR_PROJECT', size: 100 }), staleTime: 60_000 });
  const upload = useMutation({
    mutationFn: uploadStarter,
    onSuccess: async (media) => {
      await queryClient.invalidateQueries({ queryKey: ['admin', 'media'] });
      onChange(media.id ?? '');
    },
  });
  const files = projects.data?.items ?? [];
  const selected = files.find((file) => file.id === value);
  return (
    <div className="flex flex-col gap-2">
      <label htmlFor={id} className="block text-sm font-medium">{t('starter')}</label>
      <select id={id} value={value} onChange={(event) => onChange(event.target.value)} className="h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-sm">
        <option value="">{projects.isPending ? '…' : t('starterNone')}</option>
        {value && !selected ? <option value={value}>{t('starterUnknown')}</option> : null}
        {files.map((file) => (
          <option key={file.id} value={file.id}>{file.originalName}</option>
        ))}
      </select>
      <p className="text-xs text-muted">{t('starterHint')}</p>
      <div className="flex flex-wrap items-center gap-2">
        <Button variant="primary" disabled={!wide} onClick={() => setComposing(true)}>{value ? t('compose') : t('composeNew')}</Button>
        <input
          ref={input}
          type="file"
          accept=".json,application/json"
          className="sr-only"
          aria-label={t('upload')}
          tabIndex={-1}
          onChange={(event) => {
            const file = event.target.files?.[0];
            event.target.value = '';
            if (file) upload.mutate(file);
          }}
        />
        <Button pending={upload.isPending} onClick={() => input.current?.click()}>{t('upload')}</Button>
        {value ? <Button onClick={() => onChange('')}>{t('starterRemove')}</Button> : null}
      </div>
      {!wide ? <p className="text-xs text-muted">{t('composeNarrow')}</p> : null}
      {upload.isError ? <ErrorNotice error={upload.error} message={errorText(upload.error, t('uploadFailed'))} /> : null}
      {composing ? <StarterComposer starterId={value} onSaved={onChange} onClose={() => setComposing(false)} /> : null}
    </div>
  );
}

/**
 * BLOCK_JR (J3): giáo viên viết đề, soạn hay chọn dự án mẫu và đặt tiêu chí chấm (số nhân vật trên một trang, số trang, khối bắt buộc, số khối). Điểm là tỉ lệ tiêu chí đạt; server đọc
 * file em đã lưu, không chạy dự án. Chưa có frame Figma cho màn này (plan mục 4.11): dựng theo trình soạn Sân khấu Khối.
 */
export function JrEditor({ content, onChange }: EditorProps<'BLOCK_JR'>) {
  const t = useTranslations('centerAdmin.activityEditor.jr');
  const tOp = useTranslations('student.learn.jr.opcode');
  // Khối bắt buộc có sẵn trong bài mà ngoài danh sách chọn: vẫn hiện để giáo viên thấy và bỏ được.
  const extra = content.requiredOpcodes.filter((op) => !(JR_OPCODES as readonly string[]).includes(op));
  const label = (op: string) => (tOp.has(op) ? tOp(op) : op);
  return (
    <div className="flex flex-col gap-5">
      <BlocksEditor label={t('prompt')} blocks={content.prompt} onChange={(prompt) => onChange({ ...content, prompt })} />

      <StarterPicker value={content.starterMediaId} onChange={(starterMediaId) => onChange({ ...content, starterMediaId })} />

      <section className="flex flex-col gap-3">
        <h3 className="text-sm font-semibold">{t('rubricTitle')}</h3>
        <p className="text-xs text-muted">{t('rubricHint')}</p>
        {/* Cột Thuộc tính của Studio hẹp: ba ô xếp dọc (như số khối của Sân khấu Khối), không chia cột. */}
        <div className="flex flex-col gap-3 sm:max-w-xs">
          <TextInput label={t('minSprites')} hint={t('minSpritesHint')} inputMode="numeric" maxLength={1} value={content.minSprites} onChange={(minSprites) => onChange({ ...content, minSprites })} />
          <TextInput label={t('minPages')} hint={t('minPagesHint')} inputMode="numeric" maxLength={1} value={content.minPages} onChange={(minPages) => onChange({ ...content, minPages })} />
          <TextInput label={t('minBlocks')} hint={t('minBlocksHint')} inputMode="numeric" maxLength={4} value={content.minBlocks} onChange={(minBlocks) => onChange({ ...content, minBlocks })} />
        </div>
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-1 text-sm font-medium">{t('requiredBlocks')}</legend>
          <div className="grid max-h-64 gap-2 overflow-y-auto sm:grid-cols-2">
            {[...JR_OPCODES, ...extra].map((op) => (
              <Checkbox key={op} label={label(op)} checked={content.requiredOpcodes.includes(op)} onChange={(on) => onChange({ ...content, requiredOpcodes: toggle(content.requiredOpcodes, op, on) })} />
            ))}
          </div>
        </fieldset>
      </section>

      <GuideEditor kind="BLOCK_JR" guide={content.guide} onChange={(guide) => onChange({ ...content, guide })} />
      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}
