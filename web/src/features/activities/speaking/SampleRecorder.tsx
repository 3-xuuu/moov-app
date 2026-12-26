'use client';

import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useEffect, useRef, useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useHold } from '../editor/hold';
import { clock } from '../listening/AudioClip';
import { useRecorder, type Recording } from './recorder';
import { encodeWav, fileNamePart, WAV_RATE } from './wav';

const MAX_SECONDS = 30;

/** Đổi bản thu (webm hay mp4) sang WAV một kênh: api không nhận webm. */
async function toWav(recording: Blob): Promise<Blob> {
  const context = new AudioContext();
  try {
    const decoded = await context.decodeAudioData(await recording.arrayBuffer());
    // Đầu ra một kênh nên nguồn hai kênh tự được trộn; tần số của ngữ cảnh là tần số đích.
    const offline = new OfflineAudioContext(1, Math.ceil(decoded.duration * WAV_RATE), WAV_RATE);
    const source = offline.createBufferSource();
    source.buffer = decoded;
    source.connect(offline.destination);
    source.start();
    const rendered = await offline.startRendering();
    return new Blob([encodeWav(rendered.getChannelData(0), WAV_RATE)], { type: 'audio/wav' });
  } finally {
    void context.close();
  }
}

/**
 * Giáo viên tự thu giọng mẫu cho một câu (hay cả đoạn của bài nghe): thu, nghe lại, rồi mới tải lên thư viện media (bản thu hỏng không vào thư viện). Nghe lại đúng
 * file WAV sẽ lưu. Cả bài chỉ một câu được thu một lúc: `locked` là câu khác đang dùng micro, `onMic` báo mình đang dùng hay đã nhả.
 * Bài nghe dùng chữ riêng (`scope`), thu dài hơn (`maxSeconds`), có nút Huỷ lúc đang thu (`cancellable`) và báo `onActive` để ẩn phần còn lại của khung âm thanh.
 */
export function SampleRecorder({ number, text, locked, onMic, onSaved, maxSeconds = MAX_SECONDS, scope = 'centerAdmin.activityEditor.speaking.record', cancellable = false, onActive }: {
  number: number;
  text: string;
  locked: boolean;
  onMic: (on: boolean) => void;
  onSaved: (mediaId: string) => void;
  maxSeconds?: number;
  scope?: 'centerAdmin.activityEditor.speaking.record' | 'centerAdmin.activityEditor.listening.record';
  cancellable?: boolean;
  onActive?: (active: boolean) => void;
}) {
  const t = useTranslations(scope);
  const cancelled = useRef(false);
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const recorder = useRecorder();
  // `opening`: chờ người dùng cho phép micro.
  const [busy, setBusy] = useState<'opening' | 'converting' | null>(null);
  const [take, setTake] = useState<{ blob: Blob; url: string } | null>(null);
  const [problem, setProblem] = useState<'empty' | 'failed' | null>(null);
  const [done, setDone] = useState(false);
  const recording = recorder.status === 'recording';
  const phase = recording ? 'recording' : (busy ?? (take ? 'review' : 'idle'));

  const upload = useMutation({
    // Mất mạng thì phải báo lỗi để bấm lại, không nằm chờ có mạng.
    networkMode: 'always',
    mutationFn: async ({ blob, name }: { blob: Blob; name: string }) => {
      const form = new FormData();
      form.append('file', blob, name);
      const media = await api.postForm<components['schemas']['MediaView']>('/api/admin/media', form);
      // Ô chọn phải có file mới trước khi chọn nó.
      await queryClient.invalidateQueries({ queryKey: ['admin', 'media'] });
      return media;
    },
  });

  useHold(phase !== 'idle');

  const active = useRef(onActive);
  useEffect(() => {
    active.current = onActive;
  });
  useEffect(() => {
    active.current?.(phase !== 'idle');
  }, [phase]);

  useEffect(() => () => (take ? URL.revokeObjectURL(take.url) : undefined), [take]);

  // Tải lên mất vài giây, giáo viên có thể đã sửa tiếp: gọi bản `onSaved` MỚI NHẤT, không ghi đè nội dung bằng bản cũ.
  const saved = useRef(onSaved);
  const mounted = useRef(false);
  useEffect(() => {
    saved.current = onSaved;
  });
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  // Nút vừa bấm biến mất hay bị khoá: đưa focus sang nút chính của bước mới, trừ khi người dùng đã sang chỗ khác.
  const box = useRef<HTMLDivElement>(null);
  const main = useRef<HTMLButtonElement>(null);
  const moveFocus = useRef(false);
  useEffect(() => {
    if (!moveFocus.current || upload.isPending || phase === 'opening' || phase === 'converting') return;
    moveFocus.current = false;
    const active = document.activeElement;
    if (!active || active === document.body || box.current?.contains(active)) main.current?.focus();
  }, [phase, upload.isPending]);

  async function finish(taken: Recording | null) {
    onMic(false);
    moveFocus.current = true;
    if (cancelled.current) return;
    if (!taken) {
      setProblem('empty');
      return;
    }
    setBusy('converting');
    try {
      const blob = await toWav(taken.blob);
      if (mounted.current) setTake({ blob, url: URL.createObjectURL(blob) });
    } catch {
      setProblem('failed');
    }
    setBusy(null);
  }

  async function record() {
    if (busy) return;
    // Đang phát gì thì dừng: micro không thu lại tiếng đó.
    document.querySelectorAll('audio').forEach((audio) => audio.pause());
    cancelled.current = false;
    setTake(null);
    setProblem(null);
    setDone(false);
    upload.reset();
    setBusy('opening');
    onMic(true);
    moveFocus.current = true;
    const started = await recorder.start((taken) => void finish(taken), maxSeconds * 1000);
    setBusy((now) => (now === 'opening' ? null : now));
    if (!started) onMic(false);
  }

  function keep() {
    if (!take) return;
    const part = fileNamePart(text) || t('fileNameEmpty', { n: number });
    moveFocus.current = true;
    upload.mutate(
      { blob: take.blob, name: `${t('fileName', { name: part })}.wav` },
      {
        onSuccess: (media) => {
          moveFocus.current = true;
          saved.current(media.id ?? '');
          setTake(null);
          setDone(true);
        },
        onError: () => {
          moveFocus.current = true;
        },
      },
    );
  }

  const status =
    phase === 'recording' ? t('recording', { n: number })
    : phase === 'converting' ? t('converting')
    : upload.isPending ? t('uploading')
    : phase === 'review' && !upload.isError ? t('ready', { n: number })
    : done && phase === 'idle' ? t('saved', { n: number })
    : '';
  const micProblem = phase !== 'idle' ? null : recorder.status === 'denied' ? t(recorder.missing ? 'noMic' : 'denied') : recorder.status === 'unsupported' ? t('unsupported') : null;

  return (
    <div ref={box} className="flex flex-col gap-2">
      {phase === 'recording' ? (
        <div className="flex flex-wrap items-center gap-3">
          <Button key="stop" ref={main} variant="primary" className="h-11" aria-label={t('stopLabel', { n: number })} onClick={recorder.stop}>
            {t('stop')}
          </Button>
          <span className="num text-sm text-muted">{t('time', { seconds: Math.floor(recorder.elapsed / 1000), max: maxSeconds, elapsed: clock(recorder.elapsed / 1000), total: clock(maxSeconds) })}</span>
          {cancellable ? (
            <Button
              className="h-11"
              onClick={() => {
                cancelled.current = true;
                recorder.stop();
              }}
            >
              {t('cancel')}
            </Button>
          ) : null}
        </div>
      ) : phase === 'review' && take ? (
        <>
          <audio controls src={take.url} className="w-full" aria-label={t('listen', { n: number })} />
          <div className="flex flex-wrap gap-2">
            <Button key="use" ref={main} variant="primary" className="h-11" aria-label={t('useLabel', { n: number })} pending={upload.isPending} onClick={keep}>
              {t('use')}
            </Button>
            <Button key="again" className="h-11" aria-label={t('againLabel', { n: number })} disabled={upload.isPending || locked} onClick={() => void record()}>
              {t('again')}
            </Button>
          </div>
        </>
      ) : (
        <div>
          <Button key="start" ref={main} className={cancellable ? 'h-11 w-full' : 'h-11'} aria-label={t('startLabel', { n: number })} pending={phase !== 'idle'} disabled={locked} onClick={() => void record()}>
            {t('start')}
          </Button>
        </div>
      )}
      <p role="status" className={status ? 'text-sm text-muted' : 'sr-only'}>
        {status}
      </p>
      {micProblem ? <Notice tone="error">{micProblem}</Notice> : null}
      {problem && phase === 'idle' ? <Notice tone="error">{t(problem)}</Notice> : null}
      {upload.isError ? <Notice tone="error">{errorText(upload.error)}</Notice> : null}
    </div>
  );
}
