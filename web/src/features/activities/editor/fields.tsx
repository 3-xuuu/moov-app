'use client';

import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useId, useRef, useState, type ChangeEvent, type ReactNode } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { ImageSourceDialog } from '@/features/media/ImageSourceDialog';
import { Button } from '@/shared/ui/Button';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { ArrowDownIcon, ArrowUpIcon, CloseIcon } from '@/shared/ui/icons';
import { MOODS, type Mood } from '../types';
import { newKey, newTextBlock, type EBlock } from './model';
import { SAY_MAX, STEP_MAX } from './storyRules';

type MediaPage = components['schemas']['PageResponseMediaView'];
type MediaKind = 'IMAGE' | 'AUDIO' | 'VIDEO';
type MediaUsage = { stockAvailable?: boolean; maxImageBytes?: number; maxAudioBytes?: number; maxVideoBytes?: number };

// Chỉ để hộp chọn file lọc sẵn; server đọc nội dung file rồi mới quyết định loại.
const ACCEPT: Record<MediaKind, string> = {
  IMAGE: 'image/png,image/jpeg,image/webp',
  AUDIO: 'audio/mpeg,audio/mp4,audio/wav,audio/x-wav,.mp3,.m4a,.wav',
  VIDEO: 'video/mp4,video/webm,.mp4,.m4v,.webm',
};

const CONTROL = 'block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track';

/**
 * Ô nhập một dòng: dùng lại `TextField` dùng chung (nhãn thấy được, gợi ý nối với ô bằng aria-describedby) nhưng nhận `value` và
 * `onChange(value)` kiểu chuỗi cho gọn ở các editor.
 */
export function TextInput({ label, value, onChange, maxLength, hint, inputMode, list }: { label: string; value: string; onChange: (value: string) => void; maxLength?: number; hint?: ReactNode; inputMode?: 'decimal' | 'numeric' | 'text'; list?: string }) {
  return <TextField label={label} hint={hint} value={value} maxLength={maxLength} inputMode={inputMode} list={list} autoComplete={list ? 'off' : undefined} onChange={(event) => onChange(event.target.value)} />;
}

export function TextArea({ label, value, onChange, maxLength, rows = 3, hint }: { label: string; value: string; onChange: (value: string) => void; maxLength?: number; rows?: number; hint?: ReactNode }) {
  const id = useId();
  const hintId = hint ? `${id}-hint` : undefined;
  return (
    <div>
      <label htmlFor={id} className="mb-1.5 block text-sm font-medium">{label}</label>
      <textarea id={id} aria-describedby={hintId} value={value} maxLength={maxLength} rows={rows} onChange={(event) => onChange(event.target.value)} className={`${CONTROL} py-2`} />
      {hint ? <p id={hintId} className="mt-1 text-xs text-muted">{hint}</p> : null}
    </div>
  );
}

export function Checkbox({ label, checked, onChange }: { label: string; checked: boolean; onChange: (checked: boolean) => void }) {
  return (
    <label className="flex min-h-10 min-w-0 items-center gap-2 text-sm">
      <input type="checkbox" checked={checked} onChange={(event) => onChange(event.target.checked)} className="size-5 shrink-0 accent-[var(--accent)]" />
      {/* Tên sự kiện của Xưởng App dài và không có dấu cách: không cho ngắt là cả trang tràn ngang. */}
      <span className="min-w-0 wrap-anywhere">{label}</span>
    </label>
  );
}

/** Lời giải: chỉ hiện cho học sinh SAU khi nộp (api bỏ khỏi bài phát). */
export function ExplanationField({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  const t = useTranslations('centerAdmin.activityEditor');
  return <TextArea label={t('explanation')} hint={t('explanationHint')} value={value} onChange={onChange} maxLength={1000} rows={2} />;
}

/** Đổi chỗ và xoá một mục của danh sách. `index` của mục, `length` để khoá nút ở hai đầu. */
export function RowControls({ index, length, label, onMove, onRemove, minLength = 1 }: { index: number; length: number; label: string; onMove: (from: number, to: number) => void; onRemove: () => void; minLength?: number }) {
  const t = useTranslations('centerAdmin.activityEditor');
  const btn = 'flex size-11 items-center justify-center rounded-[var(--radius-control)] hover:bg-raised focus-visible:outline-2 focus-visible:outline-accent disabled:opacity-30';
  return (
    <span className="flex shrink-0">
      <button type="button" className={btn} aria-label={t('moveUp', { label })} disabled={index === 0} onClick={() => onMove(index, index - 1)}><ArrowUpIcon /></button>
      <button type="button" className={btn} aria-label={t('moveDown', { label })} disabled={index === length - 1} onClick={() => onMove(index, index + 1)}><ArrowDownIcon /></button>
      <button type="button" className={`${btn} text-negative`} aria-label={t('remove', { label })} disabled={length <= minLength} onClick={onRemove}><CloseIcon /></button>
    </span>
  );
}

/** Dời phần tử `from` tới vị trí `to`, trả mảng mới. */
export function moved<T>(list: T[], from: number, to: number): T[] {
  if (to < 0 || to >= list.length) return list;
  const next = [...list];
  const [item] = next.splice(from, 1);
  if (item === undefined) return list;
  next.splice(to, 0, item);
  return next;
}

/** Thẻ bọc một mục của danh sách (đáp án, cặp, thẻ...): tiêu đề nhỏ, nút điều khiển, nội dung. */
export function ItemCard({ title, controls, children }: { title: string; controls: ReactNode; children: ReactNode }) {
  return (
    <li className="rounded-[var(--radius-card)] border border-border bg-surface p-3">
      <div className="mb-2 flex items-center justify-between gap-2">
        <span className="text-sm font-medium text-muted">{title}</span>
        {controls}
      </div>
      <div className="flex flex-col gap-3">{children}</div>
    </li>
  );
}

// ── Chọn media từ thư viện ─────────────────────────────────────────────────────

/**
 * Chọn ảnh, audio, video của thư viện (`/admin/media`) hoặc tải file mới lên ngay tại đây. Bài tập chỉ lưu id media, URL ký dựng lúc phát (api). Danh sách tối đa
 * 100 file gần nhất (trần của một trang); thư viện lớn hơn thì cần ô tìm, làm khi có nhu cầu.
 */
export function MediaPicker({ kind, value, onChange, label }: { kind: MediaKind; value: string; onChange: (id: string) => void; label: string }) {
  const t = useTranslations('centerAdmin.activityEditor');
  const id = useId();
  const [sourcing, setSourcing] = useState(false);
  // Có tìm và nhập được ảnh kho ảnh không (api có khoá); cùng khoá với màn Thư viện media.
  const usage = useQuery({ queryKey: ['admin', 'media', 'usage'], queryFn: () => api.get<MediaUsage>('/api/admin/media/usage'), staleTime: 5 * 60_000 });
  const tMedia = useTranslations('centerAdmin.media');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const input = useRef<HTMLInputElement>(null);
  const [uploading, setUploading] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);

  async function upload(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    setProblem(null);
    const max = kind === 'IMAGE' ? usage.data?.maxImageBytes : kind === 'AUDIO' ? usage.data?.maxAudioBytes : usage.data?.maxVideoBytes;
    if (max !== undefined && file.size > max) {
      setProblem(tMedia('tooLargeFile', { name: file.name, max: Math.floor(max / 1024 / 1024) }));
      return;
    }
    setUploading(true);
    try {
      const form = new FormData();
      form.append('file', file);
      const uploaded = await api.postForm<{ id?: string; kind?: string }>('/api/admin/media', form);
      await queryClient.invalidateQueries({ queryKey: ['admin', 'media'] });
      // Loại do server đọc từ nội dung: file khác loại vẫn nằm trong thư viện nhưng không gắn vào ô này.
      if (uploaded.kind === kind && uploaded.id) onChange(uploaded.id);
      else setProblem(tMedia('unsupportedType', { name: file.name }));
    } catch (error) {
      setProblem(errorText(error));
    } finally {
      setUploading(false);
    }
  }
  const media = useQuery({
    queryKey: ['admin', 'media', 'picker', kind],
    queryFn: () => api.get<MediaPage>('/api/admin/media', { kind, size: 100 }),
    // URL ký trong danh sách sống 1 giờ; chỉ dùng để xem trước.
    staleTime: 5 * 60_000,
  });
  const files = media.data?.items ?? [];
  const selected = files.find((file) => file.id === value);

  return (
    <div>
      <label htmlFor={id} className="mb-1.5 block text-sm font-medium">{label}</label>
      <select id={id} value={value} onChange={(event) => onChange(event.target.value)} className={`${CONTROL} h-10`}>
        <option value="">{media.isPending ? '…' : t('mediaNone')}</option>
        {/* Media đã chọn mà không còn trong 100 file gần nhất: vẫn giữ trong ô chọn để lưu không làm mất. */}
        {value && !selected ? <option value={value}>{t('mediaUnknown')}</option> : null}
        {files.map((file) => (
          <option key={file.id} value={file.id}>{file.originalName}</option>
        ))}
      </select>
      {media.isError ? <p className="mt-1 text-xs text-negative">{t('mediaLoadFailed')}</p> : null}
      {files.length === 0 && media.isSuccess ? <p className="mt-1 text-xs text-muted">{t('mediaEmpty')}</p> : null}
      {selected?.url && kind === 'IMAGE' ? (
        // eslint-disable-next-line @next/next/no-img-element -- URL ký đổi mỗi giờ (AGENTS.md, mục Giao diện)
        <img src={selected.url} alt="" width={160} height={100} className="mt-2 h-auto max-h-24 w-auto rounded-[var(--radius-control)]" />
      ) : null}
      {/* Điều khoản Pixabay: ảnh dùng lại phải ghi nguồn. */}
      {selected?.attribution?.provider === 'Pixabay' ? <p className="mt-1 text-xs text-muted">{t('fromPixabay')}</p> : null}
      {selected?.url && kind === 'VIDEO' ? <video controls preload="metadata" src={selected.url} className="mt-2 max-h-48 w-full rounded-[var(--radius-control)] bg-raised" aria-label={selected.originalName} /> : null}
      <input ref={input} type="file" accept={ACCEPT[kind]} className="sr-only" tabIndex={-1} aria-hidden="true" onChange={upload} />
      <Button className="mt-2 mr-2" pending={uploading} onClick={() => input.current?.click()}>{tMedia('upload')}</Button>
      {problem ? <p role="alert" className="mt-1 text-xs text-negative">{problem}</p> : null}
      {/* Nút chỉ hiện khi api có kho ảnh (Pixabay) để nhập. */}
      {kind === 'IMAGE' && usage.data?.stockAvailable === true ? (
        <>
          <Button className="mt-2" onClick={() => setSourcing(true)}>{t('addFromSources')}</Button>
          {sourcing ? (
            <ImageSourceDialog
              onClose={() => setSourcing(false)}
              onImported={(media) => {
                // Ảnh vừa nhập đã là của trung tâm: chọn luôn, và cho danh sách của bộ chọn có nó (nhập xong api đã làm mới ['admin','media']).
                onChange(media.id ?? '');
                setSourcing(false);
              }}
            />
          ) : null}
        </>
      ) : null}
      {selected?.url && kind === 'AUDIO' ? <audio controls preload="metadata" src={selected.url} className="mt-2 w-full" aria-label={selected.originalName} /> : null}
    </div>
  );
}

/**
 * Ảnh và âm thanh tuỳ chọn của một đáp án, mục, vế hay câu hỏi. Chưa chọn thì chỉ là nút nhỏ, để danh sách đáp án không dài thêm. `of` phân biệt khi một thẻ có hai nơi
 * gắn (vế trái, vế phải). Không truyền `onImage` thì chỉ có âm thanh (vế trái đã có ô ảnh riêng).
 */
export function ChoiceMedia({ image = '', audio = '', onImage, onAudio, of }: { image?: string; audio?: string; onImage?: (id: string) => void; onAudio: (id: string) => void; of?: string }) {
  const t = useTranslations('centerAdmin.activityEditor');
  const [open, setOpen] = useState({ image: false, audio: false });
  const showImage = onImage !== undefined && (image !== '' || open.image);
  const showAudio = audio !== '' || open.audio;
  const named = (label: string) => (of ? `${label} (${of})` : label);
  return (
    <div className="flex flex-col gap-2">
      {showImage ? <MediaPicker kind="IMAGE" label={named(t('choiceImage'))} value={image} onChange={onImage} /> : null}
      {showAudio ? <MediaPicker kind="AUDIO" label={named(t('choiceAudio'))} value={audio} onChange={onAudio} /> : null}
      <div className="flex flex-wrap gap-2 empty:hidden">
        {onImage && !showImage ? <Button onClick={() => setOpen((was) => ({ ...was, image: true }))}>{named(t('attachImage'))}</Button> : null}
        {!showAudio ? <Button onClick={() => setOpen((was) => ({ ...was, audio: true }))}>{named(t('attachAudio'))}</Button> : null}
      </div>
    </div>
  );
}

// ── Danh sách khối nội dung ────────────────────────────────────────────────────

/**
 * Soạn danh sách khối (đề bài, trang lý thuyết): chữ (Markdown và công thức KaTeX), ảnh, audio, link video, đồ thị. Api kiểm tra
 * lại tất cả (biểu thức chỉ nhận ký tự và hàm toán học, khoảng hữu hạn).
 */
export function BlocksEditor({ label, blocks, onChange, story = false, optional = false }: { label: string; blocks: EBlock[]; onChange: (blocks: EBlock[]) => void; /** Đề phụ không bắt buộc (hội thoại, bài nghe): xoá được tới khối cuối. */ optional?: boolean; /** Trang CONTENT: thêm được khối dẫn chuyện SAY (lời robot) và STEP (bước thử tay). */ story?: boolean }) {
  const t = useTranslations('centerAdmin.activityEditor');
  const tg = useTranslations('centerAdmin.studio.guide');
  const titleOf = (block: EBlock) => (block.type === 'SAY' ? tg('say.title') : block.type === 'STEP' ? tg('step.title') : t(`block.${block.type}`));
  // Mỗi trường một hàm có kiểm tra loại khối: spread một union với Partial của nó thì TypeScript không giữ được liên hệ type-trường.
  const map = (key: string, change: (block: EBlock) => EBlock) => onChange(blocks.map((block) => (block._k === key ? change(block) : block)));
  const setMarkdown = (key: string, markdown: string) => map(key, (block) => (block.type === 'TEXT' ? { ...block, markdown } : block));
  const setUrl = (key: string, url: string) => map(key, (block) => (block.type === 'VIDEO' ? { ...block, url, mediaId: '' } : block));
  const setVideo = (key: string, mediaId: string) => map(key, (block) => (block.type === 'VIDEO' ? { ...block, url: '', mediaId } : block));
  const setAlt = (key: string, alt: string) => map(key, (block) => (block.type === 'IMAGE' ? { ...block, alt } : block));
  const setGraph = (key: string, patch: Partial<Record<'expressions' | 'xMin' | 'xMax' | 'yMin' | 'yMax', string>>) =>
    map(key, (block) => (block.type === 'GRAPH' ? { ...block, ...patch } : block));
  const setMedia = (key: string, mediaId: string) => map(key, (block) => (block.type === 'IMAGE' || block.type === 'AUDIO' || block.type === 'STEP' ? { ...block, mediaId } : block));
  const setSay = (key: string, text: string) => map(key, (block) => (block.type === 'SAY' || block.type === 'STEP' ? { ...block, text } : block));
  const setMood = (key: string, mood: Mood) => map(key, (block) => (block.type === 'SAY' ? { ...block, mood } : block));
  const add = (block: EBlock) => onChange([...blocks, block]);

  return (
    <fieldset className="flex flex-col gap-3">
      <legend className="mb-1 text-sm font-medium">{label}</legend>
      <ul className="flex flex-col gap-2">
        {blocks.map((block, index) => (
          <ItemCard
            key={block._k}
            title={titleOf(block)}
            controls={<RowControls index={index} length={blocks.length} minLength={optional ? 0 : 1} label={titleOf(block)} onMove={(from, to) => onChange(moved(blocks, from, to))} onRemove={() => onChange(blocks.filter((entry) => entry._k !== block._k))} />}
          >
            {block.type === 'TEXT' ? <TextArea label={t('blockText')} hint={t('blockTextHint')} value={block.markdown} maxLength={4000} rows={4} onChange={(markdown) => setMarkdown(block._k, markdown)} /> : null}
            {block.type === 'SAY' ? (
              <>
                <TextArea label={tg('say.label')} hint={<>{tg('say.hint')} <span className="num">{tg('count', { n: block.text.length, max: SAY_MAX })}</span></>} value={block.text} maxLength={SAY_MAX} rows={2} onChange={(text) => setSay(block._k, text)} />
                <MoodSelect value={block.mood} onChange={(mood) => setMood(block._k, mood)} />
              </>
            ) : null}
            {block.type === 'STEP' ? (
              <>
                <TextArea label={tg('step.label')} hint={<>{tg('step.hint')} <span className="num">{tg('count', { n: block.text.length, max: STEP_MAX })}</span></>} value={block.text} maxLength={STEP_MAX} rows={3} onChange={(text) => setSay(block._k, text)} />
                <MediaPicker kind="IMAGE" label={tg('step.image')} value={block.mediaId} onChange={(mediaId) => setMedia(block._k, mediaId)} />
              </>
            ) : null}
            {block.type === 'VIDEO' ? (
              <>
                {/* Một trong hai: đã chọn file thì ẩn ô link, đã dán link thì ẩn ô file. */}
                {!block.mediaId ? <TextInput label={t('blockVideo')} hint={t('blockVideoHint')} value={block.url} maxLength={300} onChange={(url) => setUrl(block._k, url)} /> : null}
                {block.url.trim() === '' ? <MediaPicker kind="VIDEO" label={t('blockVideoFile')} value={block.mediaId ?? ''} onChange={(mediaId) => setVideo(block._k, mediaId)} /> : null}
              </>
            ) : null}
            {block.type === 'IMAGE' ? (
              <>
                <MediaPicker kind="IMAGE" label={t('blockImage')} value={block.mediaId} onChange={(mediaId) => setMedia(block._k, mediaId)} />
                <TextInput label={t('blockAlt')} hint={t('blockAltHint')} value={block.alt} maxLength={200} onChange={(alt) => setAlt(block._k, alt)} />
              </>
            ) : null}
            {block.type === 'AUDIO' ? <MediaPicker kind="AUDIO" label={t('blockAudio')} value={block.mediaId} onChange={(mediaId) => setMedia(block._k, mediaId)} /> : null}
            {block.type === 'GRAPH' ? (
              <>
                <TextArea label={t('graphExpressions')} hint={t('graphExpressionsHint')} value={block.expressions} rows={2} onChange={(expressions) => setGraph(block._k, { expressions })} />
                <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                  <TextInput label="x min" inputMode="decimal" value={block.xMin} maxLength={12} onChange={(xMin) => setGraph(block._k, { xMin })} />
                  <TextInput label="x max" inputMode="decimal" value={block.xMax} maxLength={12} onChange={(xMax) => setGraph(block._k, { xMax })} />
                  <TextInput label="y min" inputMode="decimal" value={block.yMin} maxLength={12} onChange={(yMin) => setGraph(block._k, { yMin })} />
                  <TextInput label="y max" inputMode="decimal" value={block.yMax} maxLength={12} onChange={(yMax) => setGraph(block._k, { yMax })} />
                </div>
              </>
            ) : null}
          </ItemCard>
        ))}
      </ul>
      <div className="flex flex-wrap gap-2">
        <Button onClick={() => add(newTextBlock())}>{t('addText')}</Button>
        <Button onClick={() => add({ _k: newKey(), type: 'IMAGE', mediaId: '', alt: '' })}>{t('addImage')}</Button>
        <Button onClick={() => add({ _k: newKey(), type: 'AUDIO', mediaId: '' })}>{t('addAudio')}</Button>
        <Button onClick={() => add({ _k: newKey(), type: 'VIDEO', url: '' })}>{t('addVideo')}</Button>
        <Button onClick={() => add({ _k: newKey(), type: 'GRAPH', expressions: 'x^2', xMin: '-5', xMax: '5', yMin: '-5', yMax: '25' })}>{t('addGraph')}</Button>
        {story ? <Button onClick={() => add({ _k: newKey(), type: 'SAY', text: '', mood: 'HAPPY' })}>{tg('say.add')}</Button> : null}
        {story ? <Button onClick={() => add({ _k: newKey(), type: 'STEP', text: '', mediaId: '' })}>{tg('step.add')}</Button> : null}
      </div>
    </fieldset>
  );
}

/** Chọn cảm xúc của robot cho một khối SAY (7 cảm xúc của api); chọn bằng chữ, không bằng hình. */
export function MoodSelect({ value, onChange }: { value: Mood; onChange: (mood: Mood) => void }) {
  const t = useTranslations('centerAdmin.studio.guide');
  const id = useId();
  return (
    <div>
      <label htmlFor={id} className="mb-1.5 block text-sm font-medium">{t('mood.label')}</label>
      <select id={id} value={value} onChange={(event) => onChange(MOODS.find((mood) => mood === event.target.value) ?? 'HAPPY')} className={`${CONTROL} h-10 sm:max-w-xs`}>
        {MOODS.map((mood) => (
          <option key={mood} value={mood}>{t(`mood.${mood}`)}</option>
        ))}
      </select>
    </div>
  );
}
