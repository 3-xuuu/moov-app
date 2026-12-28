'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useId, useRef } from 'react';
import { useTranslations } from 'next-intl';
import { api, ApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { BlocksEditor, Checkbox, ExplanationField, TextArea, TextInput } from '../editor/fields';
import { GuideEditor } from '../editor/GuideEditor';
import type { EditorProps } from '../editor/model';
import { STAGE_BLOCK_OPCODES, STAGE_EVENT_OPCODES } from './opcodes';

type MediaPage = components['schemas']['PageResponseMediaView'];
type Media = components['schemas']['MediaView'];

const toggle = (list: string[], value: string, on: boolean): string[] => (on ? (list.includes(value) ? list : [...list, value]) : list.filter((item) => item !== value));

/**
 * Dự án mẫu của bài: file .sb3 do giáo viên làm sẵn (ở trình soạn khối nào cũng được, kể cả TurboWarp) rồi tải lên. Học sinh bắt đầu từ dự án này; không chọn thì em mở sân khấu trống.
 * Api kiểm file lúc tải lên (`Sb3Inspector`: cỡ, tên mục, extension) nên lỗi hiện nguyên văn.
 */
function StarterPicker({ value, onChange }: { value: string; onChange: (id: string) => void }) {
  const t = useTranslations('centerAdmin.activityEditor.stage');
  const id = useId();
  const input = useRef<HTMLInputElement>(null);
  const queryClient = useQueryClient();
  const projects = useQuery({ queryKey: ['admin', 'media', 'picker', 'PROJECT'], queryFn: () => api.get<MediaPage>('/api/admin/media', { kind: 'PROJECT', size: 100 }), staleTime: 60_000 });
  const upload = useMutation({
    mutationFn: (file: File) => {
      const form = new FormData();
      form.append('file', file);
      return api.postForm<Media>('/api/admin/media/projects', form);
    },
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
        <input
          ref={input}
          type="file"
          accept=".sb3"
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
      {upload.isError ? <ErrorNotice error={upload.error} message={upload.error instanceof ApiError ? upload.error.message : t('uploadFailed')} /> : null}
    </div>
  );
}

/**
 * BLOCK_STAGE (S3): giáo viên viết đề, chọn dự án mẫu và đặt tiêu chí chấm (nhân vật, khối, sự kiện, số khối). Điểm là tỉ lệ tiêu chí đạt; server đọc file .sb3 em đã lưu, không chạy dự án.
 * Chưa có frame Figma cho màn này (plan mục 4.10): dựng theo ngôn ngữ giao diện hiện có của Studio.
 */
export function StageEditor({ content, onChange }: EditorProps<'BLOCK_STAGE'>) {
  const t = useTranslations('centerAdmin.activityEditor.stage');
  const tOp = useTranslations('student.learn.stage.opcode');
  // Tiêu chí có sẵn trong bài mà ngoài danh sách chọn: vẫn hiện để giáo viên thấy và bỏ được.
  const extraEvents = content.requiredEvents.filter((op) => !(STAGE_EVENT_OPCODES as readonly string[]).includes(op));
  const extraBlocks = content.requiredOpcodes.filter((op) => !(STAGE_BLOCK_OPCODES as readonly string[]).includes(op));
  const label = (op: string) => (tOp.has(op) ? `${tOp(op)} · ${op}` : op);
  return (
    <div className="flex flex-col gap-5">
      <BlocksEditor label={t('prompt')} blocks={content.prompt} onChange={(prompt) => onChange({ ...content, prompt })} />

      <StarterPicker value={content.starterMediaId} onChange={(starterMediaId) => onChange({ ...content, starterMediaId })} />

      <section className="flex flex-col gap-3">
        <h3 className="text-sm font-semibold">{t('rubricTitle')}</h3>
        <p className="text-xs text-muted">{t('rubricHint')}</p>
        <TextArea label={t('requiredSprites')} hint={t('requiredSpritesHint')} value={content.requiredSprites} rows={2} maxLength={500} onChange={(requiredSprites) => onChange({ ...content, requiredSprites })} />
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-1 text-sm font-medium">{t('requiredEvents')}</legend>
          <div className="grid gap-2 sm:grid-cols-2">
            {[...STAGE_EVENT_OPCODES, ...extraEvents].map((op) => (
              <Checkbox key={op} label={label(op)} checked={content.requiredEvents.includes(op)} onChange={(on) => onChange({ ...content, requiredEvents: toggle(content.requiredEvents, op, on) })} />
            ))}
          </div>
        </fieldset>
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-1 text-sm font-medium">{t('requiredBlocks')}</legend>
          <div className="grid max-h-64 gap-2 overflow-y-auto sm:grid-cols-2">
            {[...STAGE_BLOCK_OPCODES, ...extraBlocks].map((op) => (
              <Checkbox key={op} label={label(op)} checked={content.requiredOpcodes.includes(op)} onChange={(on) => onChange({ ...content, requiredOpcodes: toggle(content.requiredOpcodes, op, on) })} />
            ))}
          </div>
        </fieldset>
        <div className="grid gap-3 sm:max-w-xl sm:grid-cols-2">
          <TextInput label={t('minBlocks')} hint={t('minBlocksHint')} inputMode="numeric" maxLength={4} value={content.minBlocks} onChange={(minBlocks) => onChange({ ...content, minBlocks })} />
          <TextInput label={t('minSprites')} hint={t('minSpritesHint')} inputMode="numeric" maxLength={2} value={content.minSprites} onChange={(minSprites) => onChange({ ...content, minSprites })} />
        </div>
      </section>

      <GuideEditor kind="BLOCK_STAGE" guide={content.guide} onChange={(guide) => onChange({ ...content, guide })} />
      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}
