'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useEffect, useId, useRef, useState } from 'react';
import { api, ApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { BUTTON_BASE, Button, CREDIT_BUTTON } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { Notice } from '@/shared/ui/Notice';
import { useHold } from '../editor/hold';
import { LISTENING_MAX_CHARS, LISTENING_MAX_LINES, type ListeningVoice } from '../editor/model';
import { SampleRecorder } from '../speaking/SampleRecorder';
import type { ListeningAudio, ListeningAudioRequest, ListeningQuote } from './api';
import { AudioClip } from './AudioClip';
import { guessLanguage, normalizeLine, scriptHash } from './script';

type MediaPage = components['schemas']['PageResponseMediaView'];
type MediaView = components['schemas']['MediaView'];
type Line = { voice: ListeningVoice; text: string };

/** Tự thu tối đa 3 phút. */
const RECORD_MAX_SECONDS = 180;
const ACCEPT = '.mp3,.m4a,.wav,audio/mpeg,audio/mp4,audio/x-m4a,audio/wav';
const FILE_NAME = /\.(mp3|m4a|wav)$/i;

/**
 * Phần âm thanh của bài nghe ở Studio: tạo bằng Giọng đọc AI (báo giá trước, trung tâm trả theo ký tự), tự thu hay tải file (không tốn ký tự), nghe thử.
 * Lời băng đổi sau khi tạo bằng AI thì nhắc tạo lại (vẫn xuất bản được); chưa có âm thanh thì không xuất bản được (api chặn).
 */
export function AudioPanel({ lines, mediaId, audioHash, fileName, onAudio }: { lines: Line[]; mediaId: string; audioHash: string | null; fileName: string; onAudio: (mediaId: string, hash: string | null) => void }) {
  const t = useTranslations('centerAdmin.activityEditor.listening.audio');
  const format = useFormatter();
  const queryClient = useQueryClient();
  const languageId = useId();
  const fileInput = useRef<HTMLInputElement>(null);
  const [confirming, setConfirming] = useState(false);
  const [chosenLanguage, setChosenLanguage] = useState<'vi' | 'en' | null>(null);
  const [recording, setRecording] = useState(false);
  // Câu kiểm tại chỗ (`message`) hay lỗi của api khi tải file (`error`).
  const [wrongFile, setWrongFile] = useState<{ message: string } | { error: unknown } | null>(null);
  const [reused, setReused] = useState(false);
  // URL của file vừa tạo hay vừa tải, để nghe thử ngay trước khi danh sách media tải lại.
  const [fresh, setFresh] = useState<{ id: string; url: string } | null>(null);
  const [currentHash, setCurrentHash] = useState<string | null>(null);
  const chars = lines.reduce((sum, line) => sum + normalizeLine(line.text).length, 0);
  const language = chosenLanguage ?? guessLanguage(lines.map((line) => line.text).join(' '));
  const ready = lines.length > 0 && lines.length <= LISTENING_MAX_LINES && chars <= LISTENING_MAX_CHARS && lines.every((line) => line.text !== '');

  const linesKey = JSON.stringify(lines);
  useEffect(() => {
    let live = true;
    void scriptHash(JSON.parse(linesKey) as Line[]).then((hash) => {
      if (live) setCurrentHash(hash);
    });
    return () => {
      live = false;
    };
  }, [linesKey]);

  const media = useQuery({
    queryKey: ['admin', 'media', 'picker', 'AUDIO'],
    queryFn: () => api.get<MediaPage>('/api/admin/media', { kind: 'AUDIO', size: 100 }),
    staleTime: 5 * 60_000,
    enabled: mediaId !== '',
  });
  const file = media.data?.items?.find((item) => item.id === mediaId);
  const url = fresh && fresh.id === mediaId ? fresh.url : (file?.url ?? null);

  const quote = useQuery({
    queryKey: ['admin', 'ai', 'listening-quote', chars],
    queryFn: () => api.get<ListeningQuote>('/api/admin/ai/listening-audio/quote', { chars }),
    enabled: confirming && ready,
    staleTime: 0,
    gcTime: 0,
  });

  // Tải lên hay tạo mất vài giây, giáo viên có thể đã sửa tiếp: gọi bản `onAudio` mới nhất, không ghi đè nội dung bằng bản cũ.
  const apply = useRef(onAudio);
  useEffect(() => {
    apply.current = onAudio;
  });

  // Cùng `requestId` thì không tính tiền hai lần: giữ id khi chưa biết lượt trước ra sao (mất mạng, quá giờ), đổi khi api đã trả lời dứt khoát.
  const request = useRef<{ key: string; id: string } | null>(null);
  const generate = useMutation({
    networkMode: 'always',
    mutationFn: (body: ListeningAudioRequest) => api.post<ListeningAudio>('/api/admin/ai/listening-audio', body),
    onSuccess: (audio) => {
      request.current = null;
      setFresh({ id: audio.mediaId, url: audio.url });
      setConfirming(false);
      setReused(audio.reused);
      apply.current(audio.mediaId, audio.scriptHash);
      void queryClient.invalidateQueries({ queryKey: ['admin', 'media'] });
    },
    onError: (error) => {
      const unknown = !(error instanceof ApiError) || error.code === 'NETWORK' || error.code === 'LISTENING_AUDIO_IN_PROGRESS' || (error.status >= 500 && error.code !== 'AI_FAILED');
      if (!unknown) request.current = null;
      // Giá đổi trong lúc chờ xác nhận, hay người không phải chủ trung tâm: đọc lại giá để hiện đúng trạng thái.
      if (error instanceof ApiError && (error.code === 'READ_ALOUD_NEEDS_PAYMENT' || error.code === 'OWNER_REQUIRED')) void queryClient.invalidateQueries({ queryKey: ['admin', 'ai', 'listening-quote'] });
    },
  });

  const upload = useMutation({
    networkMode: 'always',
    mutationFn: async (picked: File) => {
      const form = new FormData();
      form.append('file', picked);
      return api.postForm<MediaView>('/api/admin/media', form);
    },
    onSuccess: (saved) => {
      setFresh({ id: saved.id ?? '', url: saved.url ?? '' });
      apply.current(saved.id ?? '', null);
      void queryClient.invalidateQueries({ queryKey: ['admin', 'media'] });
    },
    onError: (error) => setWrongFile({ error }),
  });

  useHold(generate.isPending || upload.isPending);

  function send() {
    const credits = quote.data?.credits ?? 0;
    const key = `${language}:${currentHash}`;
    if (request.current?.key !== key) request.current = { key, id: crypto.randomUUID() };
    generate.mutate({ requestId: request.current.id, language, lines: lines.map(({ voice, text }) => ({ voice, text })), acceptedCredits: credits });
  }

  function start() {
    setWrongFile(null);
    setReused(false);
    generate.reset();
    setConfirming(true);
  }

  function pick(picked: File | undefined) {
    // Xoá giá trị ô file: chọn lại đúng file vừa bỏ vẫn phát sự kiện change.
    if (fileInput.current) fileInput.current.value = '';
    if (!picked) return;
    setWrongFile(null);
    setConfirming(false);
    generate.reset();
    if (!FILE_NAME.test(picked.name)) {
      setWrongFile({ message: t('wrongType') });
      return;
    }
    upload.mutate(picked);
  }

  const paymentError = generate.error instanceof ApiError && (generate.error.code === 'READ_ALOUD_NEEDS_PAYMENT' || generate.error.code === 'OWNER_REQUIRED');
  const failed = generate.isError && !paymentError;
  const stale = mediaId !== '' && audioHash !== null && currentHash !== null && audioHash !== currentHash;
  const view = generate.isPending ? 'generating' : failed ? 'failed' : wrongFile ? 'wrongFile' : confirming ? 'confirm' : mediaId === '' ? 'none' : stale ? 'stale' : 'ready';
  const data = quote.data;
  const short = !!data && data.available && data.credits > 0;
  const owner = !!data && data.centerCredits !== null;
  // Đang chờ tạo hay đang xác nhận thì ẩn phần giọng của thầy cô; giáo viên thiếu ký tự, AI đang tắt hay không đọc được giá thì vẫn để, vì đó là đường còn lại.
  const own = view !== 'generating' && (view !== 'confirm' || quote.isError || (!!data && (!data.available || (short && !owner))));
  const number = (value: number) => format.number(value);

  const rows = (entries: [string, string][]) => (
    <dl className="num grid grid-cols-[1fr_auto] gap-x-4 gap-y-1.5 rounded-[var(--radius-control)] border border-border bg-raised/60 px-3 py-2.5 text-sm">
      {entries.map(([label, value]) => (
        <div key={label} className="contents">
          <dt className="text-muted">{label}</dt>
          <dd className="text-right font-semibold">{value}</dd>
        </div>
      ))}
    </dl>
  );
  const clip = mediaId ? (
    url ? (
      <AudioClip key={url} src={url} playLabel={t('play')} pauseLabel={t('pause')} seekLabel={t('seek')} errorLabel={t('loadFailed')} />
    ) : (
      <p className="text-xs text-muted">{media.isPending ? '…' : t('noPreview')}</p>
    )
  ) : null;

  return (
    <fieldset className="flex min-w-0 flex-col gap-3 border-t border-border pt-3">
      <legend className="mb-1 text-sm font-medium">{t('title')}</legend>

      {recording ? null : view === 'generating' ? (
        <>
          <p role="status" className="text-sm font-semibold">
            {t('generating')}
          </p>
          <div aria-hidden="true" className="h-2.5 overflow-hidden rounded-full bg-accent-track">
            <span className="block h-full w-2/5 rounded-full bg-accent motion-safe:animate-pulse" />
          </div>
          <p className="text-sm text-muted">{t('generatingHint')}</p>
          <Button variant="primary" className="h-11" disabled>
            {t('generatingButton')}
          </Button>
        </>
      ) : view === 'failed' ? (
        <>
          <p className="text-sm font-semibold text-negative">{t('failed')}</p>
          <ErrorNotice error={generate.error} message={generate.error instanceof ApiError && generate.error.code === 'AI_FAILED' ? t('busy') : undefined} />
          <Button variant="primary" className="h-11" disabled={!ready} onClick={() => (confirming && data ? send() : start())}>
            {t('retry')}
          </Button>
        </>
      ) : view === 'wrongFile' ? (
        <>
          <p className="text-sm font-semibold text-negative">{t('badFile')}</p>
          {wrongFile && 'error' in wrongFile ? <ErrorNotice error={wrongFile.error} /> : <Notice tone="error">{wrongFile?.message}</Notice>}
        </>
      ) : view === 'confirm' ? (
        quote.isPending ? (
          <p role="status" className="text-sm text-muted">
            {t('quoting')}
          </p>
        ) : quote.isError || !data ? (
          <>
            <ErrorNotice error={quote.error} />
            <div className="grid grid-cols-2 gap-2">
              <Button className="h-11" onClick={() => setConfirming(false)}>
                {t('cancel')}
              </Button>
              <Button className="h-11" onClick={() => void quote.refetch()}>
                {t('retry')}
              </Button>
            </div>
          </>
        ) : !data.available ? (
          <>
            <Notice tone="info">{t('unavailable')}</Notice>
            <Button className="h-11" onClick={() => setConfirming(false)}>
              {t('cancel')}
            </Button>
          </>
        ) : (
          <>
            <p className="text-sm font-semibold">{short ? t('notEnough') : t('confirmTitle')}</p>
            {rows([
              [t('thisLesson'), t('chars', { n: number(chars) })],
              [t('leftover'), t('chars', { n: number(data.leftoverChars) })],
              ...(!short ? ([[t('after'), t('chars', { n: number(Math.max(0, data.leftoverChars - chars)) })]] as [string, string][]) : []),
              ...(short && owner
                ? ([
                    [t('missing'), t('chars', { n: number(Math.max(0, chars - data.leftoverChars)) })],
                    [t('buy'), t('buyValue', { credits: data.credits, chars: number(data.credits * data.charsPerCredit) })],
                    [t('balance'), t('credits', { credits: data.centerCredits ?? 0 })],
                  ] as [string, string][])
                : []),
            ])}
            {short && !owner ? (
              <Notice tone="warning">{t('ownerOnly')}</Notice>
            ) : (
              <>
                <div className="flex items-center gap-2 text-sm">
                  <label htmlFor={languageId} className="text-muted">
                    {t('language')}
                  </label>
                  <select id={languageId} value={language} onChange={(event) => setChosenLanguage(event.target.value === 'vi' ? 'vi' : 'en')} className="h-11 rounded-[var(--radius-control)] border border-control bg-surface px-2">
                    <option value="en">{t('languages.en')}</option>
                    <option value="vi">{t('languages.vi')}</option>
                  </select>
                </div>
                {paymentError ? <Notice tone="warning">{t('priceChanged')}</Notice> : null}
                <div className="grid grid-cols-2 gap-2">
                  <Button className="h-11" onClick={() => setConfirming(false)}>
                    {t('cancel')}
                  </Button>
                  {short && !data.canPay ? (
                    <Link href="/admin/wallet/topup" className={`${BUTTON_BASE} ${CREDIT_BUTTON} h-11`}>
                      {t('topup')}
                    </Link>
                  ) : (
                    <Button variant={short ? 'credit' : 'primary'} className="!h-auto min-h-11" disabled={!ready || !data.canPay || currentHash === null} onClick={send}>
                      {short ? t('payAndCreate', { credits: data.credits }) : t('create')}
                    </Button>
                  )}
                </div>
                {short ? <p className="text-xs text-muted">{t('keptLeftover')}</p> : null}
              </>
            )}
          </>
        )
      ) : view === 'none' ? (
        <>
          <p className="text-sm font-semibold">{t('none')}</p>
          <p className="text-sm text-muted">{t('noneHint')}</p>
          <Button variant="primary" className="h-11" disabled={!ready || upload.isPending} onClick={start}>
            {t('create')}
          </Button>
          {!ready ? <p className="text-xs text-muted">{t('needScript')}</p> : null}
        </>
      ) : view === 'stale' ? (
        <>
          <p className="text-sm font-semibold text-pill-warning-ink">{t('stale')}</p>
          <Notice tone="warning">{t('staleHint')}</Notice>
          {clip}
          <p className="text-xs text-muted">{t('oldVersion')}</p>
          <Button variant="primary" className="h-11" disabled={!ready} onClick={start}>
            {t('again')}
          </Button>
          <p className="num text-xs text-muted">{t('costsMore', { n: number(chars) })}</p>
        </>
      ) : (
        <>
          <p className="text-sm font-semibold text-pill-positive-ink">{t('ready')}</p>
          {clip}
          <p className="text-xs text-muted">{audioHash !== null ? t('aiVoice', { n: number(chars) }) : t('uploaded', { name: file?.originalName ?? '…' })}</p>
          {reused ? <p className="text-xs text-muted">{t('reused')}</p> : null}
        </>
      )}

      {upload.isPending ? (
        <p role="status" className="text-sm text-muted">
          {t('uploading')}
        </p>
      ) : null}

      <input ref={fileInput} type="file" accept={ACCEPT} className="sr-only" tabIndex={-1} aria-label={t('upload')} onChange={(event) => pick(event.target.files?.[0])} />
      <div className={own ? 'flex flex-col gap-2' : 'hidden'}>
        {!recording && view !== 'ready' ? <p className="text-center text-[13px] text-muted">{t('or')}</p> : null}
        {!recording && view === 'ready' ? <p className="text-center text-[13px] text-muted">{t('switchOwn')}</p> : null}
        {recording ? <p className="text-sm font-semibold">{t('recordHint')}</p> : null}
        <div className={recording ? 'flex flex-col' : 'grid grid-cols-2 items-start gap-2'}>
          <SampleRecorder
            number={1}
            text={fileName}
            locked={upload.isPending}
            maxSeconds={RECORD_MAX_SECONDS}
            scope="centerAdmin.activityEditor.listening.record"
            cancellable
            onActive={(active) => {
              setRecording(active);
              if (active) {
                setConfirming(false);
                setWrongFile(null);
                generate.reset();
              }
            }}
            onMic={() => undefined}
            onSaved={(id) => apply.current(id, null)}
          />
          {recording ? null : (
            <Button className="h-11" pending={upload.isPending} onClick={() => fileInput.current?.click()}>
              {mediaId && audioHash === null ? t('replaceFile') : t('upload')}
            </Button>
          )}
        </div>
        {!recording && mediaId && audioHash === null ? (
          <>
            <Button
              className="h-11"
              onClick={() => {
                setReused(false);
                apply.current('', null);
              }}
            >
              {t('removeFile')}
            </Button>
            <p className="text-xs text-muted">{t('newFileHint')}</p>
          </>
        ) : null}
        {!recording ? <p className="text-xs text-muted">{t('accepts')}</p> : null}
        {!recording && view === 'wrongFile' ? (
          <Button variant="primary" className="h-11" disabled={!ready} onClick={start}>
            {t('create')}
          </Button>
        ) : null}
      </div>
    </fieldset>
  );
}
