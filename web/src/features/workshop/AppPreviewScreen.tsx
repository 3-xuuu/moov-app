'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useEffect, useMemo, useRef, useState } from 'react';
import { useStudentMe } from '@/features/student/ui/useStudentMe';
import type { Asset } from './Designer';
import type { Project } from './model';
import { proxyTranslate } from './aiProxy';
import { RunnerView } from './RunnerView';
import { useSensorsAllowed } from './useSensorsAllowed';

type Snapshot = { courseId: string; lessonId: string; activityId: string; version: number; design: Project['design']; blocks: Project['blocks']; assets?: Asset[] };

function parseSnapshot(raw: string): Snapshot | null {
  try {
    const value = JSON.parse(raw) as Partial<Snapshot>;
    if (typeof value.courseId !== 'string' || typeof value.lessonId !== 'string' || typeof value.activityId !== 'string' || typeof value.version !== 'number' || !value.design || !Array.isArray(value.blocks)) return null;
    return value as Snapshot;
  } catch {
    return null;
  }
}

/**
 * Chạy thử app trên máy thứ hai (B28, U20): em nhập mã `MV-XXXX` ở máy đang làm app (máy này đăng nhập CÙNG tài khoản), trang nhận dự án qua SSE và chạy nó; em sửa ở máy kia
 * thì máy này nhận bản mới và chạy lại. Không giành chỗ "máy đang học". Ảnh và âm thanh lấy từ bài (tải bài một lần khi nhận bản đầu).
 */
export function AppPreviewScreen() {
  const t = useTranslations('student.learn.appBuilder.preview');
  const me = useStudentMe();
  const sensorsAllowed = useSensorsAllowed(true);
  const [input, setInput] = useState('');
  const [snapshot, setSnapshot] = useState<Snapshot | null>(null);
  const [status, setStatus] = useState<'idle' | 'waiting' | 'invalid' | 'ended'>('idle');
  const source = useRef<EventSource | null>(null);

  useEffect(() => () => source.current?.close(), []);

  function connect(event: React.FormEvent) {
    event.preventDefault();
    const code = input.trim().toUpperCase();
    if (!/^MV-[A-Z0-9]{4}$/.test(code)) {
      setStatus('invalid');
      return;
    }
    source.current?.close();
    setStatus('waiting');
    setSnapshot(null);
    let received = false;
    const stream = new EventSource(`/api/student/app-preview/${code}/events`);
    source.current = stream;
    stream.addEventListener('state', (message) => {
      const next = parseSnapshot((message as MessageEvent<string>).data);
      if (!next) return;
      received = true;
      setSnapshot((old) => (old && old.version > next.version ? old : next));
    });
    stream.addEventListener('end', () => {
      stream.close();
      setStatus('ended');
    });
    // Mã sai hay hết hạn: api trả 404 nên EventSource báo lỗi trước khi có ảnh chụp nào.
    stream.onerror = () => {
      // Luồng chỉ sống tới hết hạn mã: đóng sau khi đã nhận bản đầu là mã hết hạn (không phải cứ báo "đang chạy mãi").
      stream.close();
      setStatus(received ? 'ended' : 'invalid');
    };
  }

  // Đối tượng dự án ổn định giữa các lần render: RunnerView chạy lại từ đầu mỗi khi dự án đổi định danh.
  const project = useMemo(() => (snapshot ? { design: snapshot.design, blocks: snapshot.blocks } : null), [snapshot]);
  const assets = snapshot?.assets ?? [];

  if (me.isPending) return null;
  if (!me.data) {
    return (
      <div className="mx-auto max-w-md px-4 pt-[max(env(safe-area-inset-top),1.5rem)]">
        <Link href="/" className="font-display font-bold text-site-navy underline">
          {t('signIn')}
        </Link>
      </div>
    );
  }

  return (
    <div className="mx-auto flex w-full max-w-xl flex-col gap-4 px-4 pb-10 pt-[max(env(safe-area-inset-top),1.5rem)]">
      <h1 className="font-display text-2xl font-bold">{t('title')}</h1>
      <p className="text-[15px] text-muted">{t('intro')}</p>
      <form onSubmit={connect} className="flex gap-2">
        <label className="sr-only" htmlFor="preview-code">
          {t('codeLabel')}
        </label>
        <input
          id="preview-code"
          value={input}
          onChange={(event) => setInput(event.target.value)}
          placeholder="MV-XXXX"
          maxLength={7}
          autoCapitalize="characters"
          autoComplete="off"
          className="h-12 min-w-0 flex-1 rounded-xl border-2 border-control bg-white px-3 font-mono text-lg uppercase tracking-widest"
        />
        <button type="submit" className="h-12 rounded-xl bg-primary px-5 font-semibold text-white">
          {t('connect')}
        </button>
      </form>
      <div role="status" aria-live="polite" className="text-sm">
        {status === 'waiting' && !snapshot ? <span className="text-muted">{t('waiting')}</span> : null}
        {status === 'invalid' ? <span className="text-negative">{t('invalid')}</span> : null}
        {status === 'ended' ? <span className="text-negative">{t('ended')}</span> : null}
        {snapshot && status === 'waiting' ? <span className="text-positive">{t('live')}</span> : null}
      </div>
      {snapshot && project ? <RunnerView project={project} assets={assets} restartKey={snapshot.version} sensorsAllowed={sensorsAllowed} translate={proxyTranslate} storage={me.data?.student?.id ? `project:${me.data.student.id}:${snapshot.courseId}:${snapshot.activityId}` : undefined} /> : null}
    </div>
  );
}
