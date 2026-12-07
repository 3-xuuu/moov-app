'use client';

/* eslint-disable @next/next/no-img-element -- icon PNG dựng sẵn và mã QR data URL: không cần image optimizer */
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useEffect, useId, useRef, useState } from 'react';
import { ApiError, api } from '@/shared/api/http';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { useOrigin } from '@/shared/useOrigin';
import { appIconUrl, APP_ICONS, DEFAULT_APP_ICON } from './appIcons';

type Visibility = 'SELF' | 'LINK';
export type Publication = { published: boolean; visibility?: Visibility; name?: string; icon?: string; version?: number; token?: string; updatedAt?: string };

const NAME_MAX = 30;
const BTN = 'min-h-11 rounded-lg px-4 text-sm font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-50';
const BTN_PRIMARY = `${BTN} bg-primary text-on-primary`;
const BTN_PLAIN = `${BTN} border border-control bg-surface hover:bg-raised`;

/** Mã QR vẽ ở MÁY em (thư viện `qrcode`, tải khi cần): link app chứa token nên không gửi tới dịch vụ ngoài nào để tạo ảnh. */
function useQr(url: string | null) {
  return useQuery({
    queryKey: ['student', 'publication', 'qr', url],
    queryFn: async () => (await import('qrcode')).toDataURL(url ?? '', { margin: 1, width: 240, errorCorrectionLevel: 'M' }),
    enabled: !!url,
    staleTime: Infinity,
  });
}

/**
 * Xuất bản app của em thành app cài lên điện thoại (E2): đặt tên, chọn icon, chọn ai mở được (SELF: chỉ em, cần đăng nhập; LINK: ai có link, cần bố mẹ mở khoá
 * bằng PIN), rồi hiện link và mã QR. Mỗi lời gọi đều qua api của E1, nên giới hạn thật nằm ở server: hộp này chỉ báo lỗi cho dễ hiểu.
 *
 * `prepare` lưu dự án trước khi xuất bản (api chỉ xuất bản dự án đã lưu). Xuất bản lại giữ nguyên link và đổi nội dung thành bản em đang làm.
 */
export function PublishDialog({ courseId, activityId, defaultName, prepare, onClose }: { courseId: string; activityId: string; defaultName: string; prepare: () => Promise<void>; onClose: () => void }) {
  const t = useTranslations('student.learn.appBuilder.publish');
  const queryClient = useQueryClient();
  const base = `/api/student/courses/${courseId}/activities/${activityId}/publication`;
  const key = ['student', 'publication', activityId];
  const dialog = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const nameId = useId();
  const pinId = useId();
  const origin = useOrigin();

  const current = useQuery({ queryKey: key, queryFn: () => api.get<Publication>(base) });
  const [name, setName] = useState<string | null>(null);
  const [icon, setIcon] = useState<string | null>(null);
  const [visibility, setVisibility] = useState<Visibility | null>(null);
  const [needPin, setNeedPin] = useState(false);
  const [pin, setPin] = useState('');
  const [confirm, setConfirm] = useState<'rotate' | 'unpublish' | null>(null);
  const [copied, setCopied] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const element = dialog.current;
    if (element && !element.open) element.showModal();
    return () => element?.close();
  }, []);

  const saved = current.data;
  const shownName = name ?? saved?.name ?? defaultName.slice(0, NAME_MAX);
  const shownIcon = icon ?? saved?.icon ?? DEFAULT_APP_ICON;
  const shownVisibility = visibility ?? saved?.visibility ?? 'SELF';
  // Ô PIN chỉ cần khi em chọn LINK: đổi về "Chỉ mình em" thì không còn đòi PIN phụ huynh và nút xuất bản dùng được ngay.
  const pinRequired = needPin && shownVisibility === 'LINK';
  const url = saved?.published && saved.token && origin ? `${origin}/my-apps/${saved.token}` : null;
  const qr = useQr(url);

  function message(failure: unknown): string {
    if (failure instanceof ApiError) {
      if (failure.code === 'APP_TEXT_NOT_ALLOWED' || failure.code === 'APP_NAME_INVALID' || failure.code === 'PROJECT_INVALID') return `${t(`error.${failure.code}`)} ${failure.message}`.trim();
      if (t.has(`error.${failure.code}`)) return t(`error.${failure.code}`);
    }
    return t('error.generic');
  }

  const publish = useMutation({
    mutationFn: async () => {
      await prepare();
      // Cookie phiên phụ huynh chỉ đi kèm request tới `/api/student/parent` (api đặt Path như vậy): xuất bản LINK phải đi đường đó thì api mới thấy PIN đã nhập.
      const path = shownVisibility === 'LINK' ? base.replace('/api/student/', '/api/student/parent/') : base;
      return api.put<Publication>(path, { visibility: shownVisibility, name: shownName.trim(), icon: shownIcon });
    },
    onSuccess: (next) => {
      queryClient.setQueryData(key, next);
      setError(null);
      setNeedPin(false);
      setPin('');
      setName(null);
      setIcon(null);
      setVisibility(null);
    },
    onError: (failure) => {
      // Link công khai là việc của bố mẹ: chưa mở khoá thì hỏi PIN ngay trong hộp rồi xuất bản lại.
      if (failure instanceof ApiError && failure.code === 'PARENT_LOCKED') {
        setNeedPin(true);
        setError(null);
        return;
      }
      setError(message(failure));
    },
  });

  const unlock = useMutation({
    mutationFn: () => api.post<unknown>('/api/student/parent/unlock', { pin }),
    onSuccess: () => {
      setError(null);
      publish.mutate();
    },
    onError: (failure) => setError(failure instanceof ApiError && failure.code === 'PIN_INVALID' ? t('error.PIN_INVALID') : message(failure)),
  });

  const rotate = useMutation({
    mutationFn: () => api.post<Publication>(`${base}/rotate`),
    onSuccess: (next) => {
      queryClient.setQueryData(key, next);
      setConfirm(null);
      setError(null);
    },
    onError: (failure) => {
      setConfirm(null);
      setError(message(failure));
    },
  });

  const unpublish = useMutation({
    mutationFn: () => api.del<unknown>(base),
    onSuccess: () => {
      queryClient.setQueryData(key, { published: false } satisfies Publication);
      setConfirm(null);
      setError(null);
    },
    onError: (failure) => {
      setConfirm(null);
      setError(message(failure));
    },
  });

  async function copy() {
    if (!url) return;
    try {
      await navigator.clipboard.writeText(url);
    } catch {
      return;
    }
    setCopied(true);
    window.setTimeout(() => setCopied(false), 2000);
  }

  const busy = publish.isPending || unlock.isPending;
  const nameOk = shownName.trim().length > 0 && Array.from(shownName).length <= NAME_MAX;

  return (
    <>
      <dialog
        ref={dialog}
        aria-labelledby={titleId}
        onCancel={(event) => {
          event.preventDefault();
          if (!busy) onClose();
        }}
        className="m-auto max-h-[92dvh] w-[min(30rem,calc(100vw-1.5rem))] overflow-y-auto rounded-[var(--radius-card)] bg-surface p-5 text-ink shadow-xl backdrop:bg-black/50"
      >
        <div className="flex flex-col gap-4">
          <h2 id={titleId} className="font-display text-xl font-bold">{t('title')}</h2>

          {current.isLoading ? <div className="h-32 animate-pulse rounded-lg bg-raised motion-reduce:animate-none" aria-busy="true" /> : null}
          {current.isError ? <p role="alert" className="text-negative">{t('error.generic')}</p> : null}

          {saved ? (
            <>
              <div className="flex flex-col gap-1.5">
                <label htmlFor={nameId} className="text-sm font-semibold">{t('name')}</label>
                <input id={nameId} value={shownName} onChange={(event) => setName(event.target.value)} maxLength={NAME_MAX} className="min-h-11 rounded-lg border border-control bg-surface px-3" />
              </div>

              <fieldset className="flex flex-col gap-1.5">
                <legend className="text-sm font-semibold">{t('icon')}</legend>
                <div className="flex flex-wrap gap-2" role="radiogroup" aria-label={t('icon')}>
                  {APP_ICONS.map((item) => (
                    <button
                      key={item.key}
                      type="button"
                      role="radio"
                      aria-checked={shownIcon === item.key}
                      aria-label={t(`iconName.${item.key}`)}
                      onClick={() => setIcon(item.key)}
                      className={`size-12 overflow-hidden rounded-xl border-2 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${shownIcon === item.key ? 'border-primary' : 'border-transparent'}`}
                    >
                      <img src={appIconUrl(item.key, 192)} alt="" width={48} height={48} className="size-full" />
                    </button>
                  ))}
                </div>
              </fieldset>

              <fieldset className="flex flex-col gap-2">
                <legend className="text-sm font-semibold">{t('who')}</legend>
                {(['SELF', 'LINK'] as const).map((value) => (
                  <label key={value} className="flex cursor-pointer items-start gap-2 rounded-lg border border-control p-2.5 has-[:checked]:border-primary has-[:checked]:bg-accent-soft">
                    <input type="radio" name="visibility" checked={shownVisibility === value} onChange={() => setVisibility(value)} className="mt-1" />
                    <span className="text-sm">
                      <strong className="block">{t(`visibility.${value}`)}</strong>
                      <span className="text-muted">{t(`visibilityHint.${value}`)}</span>
                    </span>
                  </label>
                ))}
              </fieldset>

              {pinRequired ? (
                <div className="flex flex-col gap-1.5 rounded-lg border border-control bg-raised p-3">
                  <label htmlFor={pinId} className="text-sm font-semibold">{t('pin')}</label>
                  <p className="text-sm text-muted">{t('pinHint')}</p>
                  <div className="flex gap-2">
                    <input
                      id={pinId}
                      value={pin}
                      onChange={(event) => setPin(event.target.value.replace(/\D/g, '').slice(0, 4))}
                      inputMode="numeric"
                      autoComplete="off"
                      type="password"
                      className="num min-h-11 w-28 rounded-lg border border-control bg-surface px-3 text-center tracking-widest"
                    />
                    <button type="button" disabled={pin.length !== 4 || busy} onClick={() => unlock.mutate()} className={BTN_PRIMARY}>
                      {t('unlock')}
                    </button>
                  </div>
                </div>
              ) : null}

              {error ? <p role="alert" className="text-sm text-negative">{error}</p> : null}

              <div className="flex flex-wrap gap-2">
                <button type="button" disabled={busy || !nameOk || pinRequired} onClick={() => publish.mutate()} className={BTN_PRIMARY}>
                  {busy ? t('publishing') : saved.published ? t('update') : t('publish')}
                </button>
              </div>

              {saved.published ? (
                <section aria-label={t('linkTitle')} className="flex flex-col gap-3 border-t border-control pt-4">
                  <h3 className="font-semibold">{t('linkTitle')}</h3>
                  {url ? (
                    <>
                      <p className="break-all rounded-lg bg-raised p-2 text-sm" data-testid="publication-url">{url}</p>
                      {qr.data ? <img src={qr.data} alt={t('qrAlt')} width={160} height={160} className="size-40 self-center rounded-lg" /> : null}
                      <div className="flex flex-wrap gap-2">
                        <button type="button" onClick={() => void copy()} className={BTN_PLAIN}>{copied ? t('copied') : t('copy')}</button>
                        {typeof navigator !== 'undefined' && typeof navigator.share === 'function' ? (
                          <button type="button" onClick={() => void navigator.share({ title: saved.name, url }).catch(() => {})} className={BTN_PLAIN}>{t('share')}</button>
                        ) : null}
                      </div>
                    </>
                  ) : null}
                  <ol className="list-decimal space-y-1 pl-5 text-sm text-muted">
                    <li>{t('step1')}</li>
                    <li>{t('step2')}</li>
                    <li>{t('step3')}</li>
                  </ol>
                  {saved.visibility === 'SELF' ? <p className="text-sm text-muted">{t('selfNote')}</p> : <p className="text-sm text-muted">{t('linkNote')}</p>}
                  <div className="flex flex-wrap gap-2">
                    <button type="button" onClick={() => setConfirm('rotate')} className={BTN_PLAIN}>{t('rotate')}</button>
                    <button type="button" onClick={() => setConfirm('unpublish')} className={`${BTN_PLAIN} text-negative`}>{t('unpublish')}</button>
                  </div>
                </section>
              ) : null}
            </>
          ) : null}

          <div className="flex justify-end">
            <button type="button" disabled={busy} onClick={onClose} className={BTN_PLAIN}>{t('close')}</button>
          </div>
        </div>
      </dialog>

      {confirm === 'rotate' ? (
        <ConfirmDialog title={t('rotateTitle')} confirmLabel={t('rotateConfirm')} cancelLabel={t('cancel')} pending={rotate.isPending} error={null} onConfirm={() => rotate.mutate()} onCancel={() => setConfirm(null)}>
          {t('rotateBody')}
        </ConfirmDialog>
      ) : null}
      {confirm === 'unpublish' ? (
        <ConfirmDialog title={t('unpublishTitle')} confirmLabel={t('unpublishConfirm')} cancelLabel={t('cancel')} pending={unpublish.isPending} error={null} onConfirm={() => unpublish.mutate()} onCancel={() => setConfirm(null)}>
          {t('unpublishBody')}
        </ConfirmDialog>
      ) : null}
    </>
  );
}
