'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { STUDENT_ME_KEY } from './useStudentMe';

type DeviceList = components['schemas']['DeviceList'];

const DEVICES_KEY = ['student', 'devices'] as const;

/** Thiết bị của tài khoản (Câu 18; Figma V3-14): số máy đã dùng, xoá máy cũ (hỏi lại trước), đăng ký máy này khi đã đủ máy. */
export function DevicesPanel() {
  const t = useTranslations('student.devices');
  const format = useFormatter();
  const queryClient = useQueryClient();
  const [confirmId, setConfirmId] = useState<string | null>(null);
  const devices = useQuery({ queryKey: DEVICES_KEY, queryFn: () => api.get<DeviceList>('/api/student/devices') });

  const changed = (list?: DeviceList) => {
    if (list) queryClient.setQueryData(DEVICES_KEY, list);
    void queryClient.invalidateQueries({ queryKey: DEVICES_KEY });
    void queryClient.invalidateQueries({ queryKey: STUDENT_ME_KEY });
  };
  const remove = useMutation({ mutationFn: (id: string) => api.del<void>(`/api/student/devices/${id}`), onSuccess: () => changed() });
  const register = useMutation({ mutationFn: () => api.post<DeviceList>('/api/student/devices/current'), onSuccess: changed });

  if (!devices.data) return devices.isError ? <LoadError error={devices.error} onRetry={() => void devices.refetch()} /> : null;
  const list = devices.data;
  const error = remove.error ?? register.error;
  const used = (list.devices ?? []).length;
  const max = list.maxDevices ?? 0;
  const confirming = (list.devices ?? []).find((device) => device.id === confirmId) ?? null;

  return (
    <section aria-labelledby="devices-title" className="rounded-[calc(20px*var(--tenant-radius-scale,1))] border-2 border-site-lift bg-white p-5 shadow-[0_4px_0_var(--site-lift)]">
      <h2 id="devices-title" className="font-display text-lg font-bold text-site-ink">{t('title')}</h2>
      <div className="mt-3 flex items-center gap-3 rounded-xl bg-site-paper-2 px-4 py-3">
        <span aria-hidden="true" className="flex gap-1">
          {Array.from({ length: max }, (_, slot) => `slot-${slot + 1}`).map((slot, position) => (
            <span key={slot} className={`h-3 w-7 rounded-full ${position < used ? 'bg-site-green' : 'bg-site-lift'}`} />
          ))}
        </span>
        <span>
          <span className="num block font-display font-bold text-site-ink">{t('used', { used, max })}</span>
          <span className="block text-sm text-site-muted">{t('hint', { max })}</span>
        </span>
      </div>
      {list.currentRegistered ? null : (
        <div className="mt-3"><Notice tone="info">{t('notRegistered')}</Notice></div>
      )}
      {error ? <div className="mt-3"><ErrorNotice error={error} /></div> : null}
      <ul className="mt-3 flex flex-col gap-2">
        {(list.devices ?? []).map((device) => (
          <li key={device.id} className="flex min-h-16 items-center gap-3 rounded-xl border-2 border-site-lift px-3 py-2">
            <span aria-hidden="true" className={`grid size-10 shrink-0 place-items-center rounded-xl ${device.current ? 'bg-site-cyan-soft text-site-cyan-ink' : 'bg-site-paper-2 text-site-navy'}`}>
              <PhoneIcon />
            </span>
            <span className="min-w-0 flex-1">
              <span className="block truncate font-display font-semibold text-site-ink">{device.label ?? '—'}</span>
              <span className="num block text-[13px] text-site-muted">
                {t('lastSeen', { date: device.lastSeenAt ? format.dateTime(new Date(device.lastSeenAt), { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' }) : '—' })}
              </span>
            </span>
            {device.current ? (
              <span className="shrink-0 rounded-lg bg-pill-positive-bg px-2.5 py-1 font-display text-[13px] font-bold text-pill-positive-ink">{t('current')}</span>
            ) : (
              <button
                type="button"
                aria-label={t('removeNamed', { name: device.label ?? '' })}
                onClick={() => setConfirmId(device.id ?? null)}
                className="h-11 shrink-0 touch-manipulation rounded-xl px-3 font-display text-[15px] font-bold text-site-red-ink hover:bg-site-red-soft focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy"
              >
                {t('remove')}
              </button>
            )}
          </li>
        ))}
      </ul>
      <p className="mt-3 rounded-xl bg-site-reward-soft px-4 py-3 text-sm text-site-orange-ink">{t('removeLeft', { n: list.selfRemovalsLeft ?? 0 })}</p>
      {list.currentRegistered ? null : (
        <Button variant="primary" className="mt-3 h-12 w-full rounded-2xl" pending={register.isPending} onClick={() => register.mutate()}>
          {t('register')}
        </Button>
      )}
      {confirming ? (
        // Hỏi lại trước khi xoá (V3-14): xoá máy tốn một lượt tự xoá trong năm nếu máy đó từng học.
        <div role="alertdialog" aria-labelledby="remove-title" aria-describedby="remove-text" className="mt-3 rounded-2xl border-2 border-negative bg-pill-negative-bg p-4">
          <p id="remove-title" className="font-display text-lg font-bold text-pill-negative-ink">{t('confirmTitle', { name: confirming.label ?? '' })}</p>
          <p id="remove-text" className="mt-1 text-[15px] text-site-text">{t('confirmText', { n: list.selfRemovalsLeft ?? 0 })}</p>
          <div className="mt-3 flex gap-3">
            <button type="button" autoFocus onClick={() => setConfirmId(null)} className="h-12 flex-1 touch-manipulation rounded-2xl border-2 border-site-lift bg-white font-display font-bold text-site-ink focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy">
              {t('cancel')}
            </button>
            <button
              type="button"
              disabled={remove.isPending}
              onClick={() => remove.mutate(confirming.id ?? '', { onSettled: () => setConfirmId(null) })}
              className="h-12 flex-1 touch-manipulation rounded-2xl bg-negative font-display font-bold text-white disabled:opacity-60 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy"
            >
              {t('confirmRemove')}
            </button>
          </div>
        </div>
      ) : null}
    </section>
  );
}

function PhoneIcon() {
  return (
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden="true">
      <rect width="14" height="20" x="5" y="2" rx="2" />
      <path d="M12 18h.01" />
    </svg>
  );
}
