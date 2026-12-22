'use client';

import { useTranslations } from 'next-intl';
import { useRef, useState, type DragEvent } from 'react';
import { Button } from '@/shared/ui/Button';
import { FILE_ACCEPT, FILE_MAX_BYTES, isSupportedFile } from './aiGenerate';

type Reason = 'duplicate' | 'type' | 'count' | 'total';

const mb = (bytes: number) => (bytes / 1024 / 1024).toFixed(1);
const sameFile = (a: File, b: File) => a.name === b.name && a.size === b.size && a.lastModified === b.lastModified;

/**
 * Tài liệu nguồn của AI tạo khoá và tạo đề: nhiều file, chọn hay kéo thả, thêm dần. Danh sách chỉ giữ file hợp lệ (api cũng kiểm số file và tổng 30MB); file bị loại được nêu tên và lý do,
 * không chặn các file còn lại.
 */
export function SourceFilesField({ files, onChange, max, label, disabled }: { files: File[]; onChange: (next: File[]) => void; max: number; label: string; disabled?: boolean }) {
  const t = useTranslations('centerAdmin.aiSources');
  const input = useRef<HTMLInputElement>(null);
  const [rejected, setRejected] = useState<Partial<Record<Reason, string[]>>>({});
  const [over, setOver] = useState(false);
  const total = files.reduce((sum, file) => sum + file.size, 0);

  function add(picked: File[]) {
    // Xoá giá trị ô file: không thì chọn lại đúng file vừa bỏ sẽ không phát sự kiện change.
    if (input.current) input.current.value = '';
    if (disabled) return;
    const next = [...files];
    const out: Partial<Record<Reason, string[]>> = {};
    let size = total;
    for (const file of picked) {
      // Trùng tên, dung lượng và ngày sửa coi là cùng một file; vẫn báo, vì hai file khác nội dung cũng có thể trùng ba thứ đó.
      const reason: Reason | null = next.some((other) => sameFile(other, file)) ? 'duplicate' : !isSupportedFile(file) ? 'type' : next.length >= max ? 'count' : size + file.size > FILE_MAX_BYTES ? 'total' : null;
      if (reason) {
        out[reason] = [...(out[reason] ?? []), file.name];
      } else {
        next.push(file);
        size += file.size;
      }
    }
    setRejected(out);
    onChange(next);
  }

  // Luôn chặn mặc định, kể cả khi đang khoá: không thì trình duyệt mở file thay cho trang.
  function dragOver(event: DragEvent) {
    event.preventDefault();
    if (!disabled) setOver(true);
  }

  function drop(event: DragEvent) {
    event.preventDefault();
    setOver(false);
    add(Array.from(event.dataTransfer.files));
  }

  return (
    <div
      onDragOver={dragOver}
      onDragLeave={() => setOver(false)}
      onDrop={drop}
      className={`rounded-[var(--radius-card)] border border-dashed bg-surface p-4 ${over ? 'border-accent' : 'border-control'}`}
    >
      <input ref={input} type="file" multiple accept={FILE_ACCEPT} className="sr-only" tabIndex={-1} aria-label={label} disabled={disabled} onChange={(event) => add(Array.from(event.target.files ?? []))} />
      {files.length === 0 ? (
        <p className="text-sm text-muted">{t('hint', { max })}</p>
      ) : (
        <ul className="flex flex-col gap-2">
          {files.map((file) => (
            <li key={`${file.name}|${file.size}|${file.lastModified}`} className="flex items-center justify-between gap-3">
              <p className="min-w-0 text-sm break-all">
                <b className="font-semibold">{file.name}</b> <span className="num text-muted">· {t('size', { mb: mb(file.size) })}</span>
              </p>
              <Button
                variant="ghost"
                disabled={disabled}
                aria-label={t('removeNamed', { name: file.name })}
                onClick={() => {
                  setRejected({});
                  onChange(files.filter((other) => other !== file));
                }}
              >
                {t('remove')}
              </Button>
            </li>
          ))}
        </ul>
      )}
      <div className="mt-3 flex flex-wrap items-center gap-3">
        <Button onClick={() => input.current?.click()} disabled={disabled || files.length >= max}>
          {files.length ? t('more') : t('choose')}
        </Button>
        {files.length ? <span className="num text-xs text-muted">{t('summary', { count: files.length, max, mb: mb(total) })}</span> : null}
      </div>
      {(Object.keys(rejected) as Reason[]).map((reason) => (
        <p key={reason} role="alert" className="mt-2 text-xs break-all text-negative">
          {t(`rejected.${reason}`, { names: (rejected[reason] ?? []).join(', '), max })}
        </p>
      ))}
    </div>
  );
}
