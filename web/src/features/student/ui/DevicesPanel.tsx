'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { STUDENT_ME_KEY } from './useStudentMe';

type DeviceList = components['schemas']['DeviceList'];

const DEVICES_KEY = ['student', 'devices'] as const;

/** Thiết bị của tài khoản (Câu 18): xoá máy cũ, đăng ký máy này khi tài khoản đã đủ máy. */
export function DevicesPanel() {
  const t = useTranslations('student.devices');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const devices = useQuery({ queryKey: DEVICES_KEY, queryFn: () => api.get<DeviceList>('/api/student/devices') });

  const changed = (list?: DeviceList) => {
    if (list) queryClient.setQueryData(DEVICES_KEY, list);
    void queryClient.invalidateQueries({ queryKey: DEVICES_KEY });
    void queryClient.invalidateQueries({ queryKey: STUDENT_ME_KEY });
  };
  const remove = useMutation({ mutationFn: (id: string) => api.del<void>(`/api/student/devices/${id}`), onSuccess: () => changed() });
  const register = useMutation({ mutationFn: () => api.post<DeviceList>('/api/student/devices/current'), onSuccess: changed });

  if (!devices.data) return devices.isError ? <Notice tone="error">{errorText(devices.error)}</Notice> : null;
  const list = devices.data;
  const error = remove.error ?? register.error;

  return (
    <section aria-labelledby="devices-title" className="rounded-[20px] border-2 border-site-lift bg-white p-5 shadow-[0_4px_0_var(--site-lift)]">
      <h2 id="devices-title" className="font-display text-lg font-bold text-site-ink">{t('title')}</h2>
      <p className="mt-1 text-sm text-muted">{t('hint', { max: list.maxDevices ?? 0 })}</p>
      {list.currentRegistered ? null : (
        <div className="mt-3"><Notice tone="info">{t('notRegistered')}</Notice></div>
      )}
      {error ? <div className="mt-3"><Notice tone="error">{errorText(error)}</Notice></div> : null}
      <ul className="mt-3 flex flex-col">
        {(list.devices ?? []).map((device) => (
          <li key={device.id} className="flex min-h-12 items-center justify-between gap-3 border-t border-rule py-2 first:border-t-0">
            <span className="min-w-0">
              <span className="flex items-center gap-2 font-medium">
                <span className="truncate">{device.label ?? '—'}</span>
                {device.current ? <StatusPill tone="accent">{t('current')}</StatusPill> : null}
              </span>
              <span className="num block text-[13px] text-muted">
                {t('lastSeen', { date: device.lastSeenAt ? format.dateTime(new Date(device.lastSeenAt), { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' }) : '—' })}
              </span>
            </span>
            <Button variant="danger" className="h-11" pending={remove.isPending && remove.variables === device.id} onClick={() => remove.mutate(device.id ?? '')}>
              {t('remove')}
            </Button>
          </li>
        ))}
      </ul>
      <p className="mt-2 text-xs text-muted">{t('removeLeft', { n: list.selfRemovalsLeft ?? 0 })}</p>
      {list.currentRegistered ? null : (
        <Button variant="primary" className="mt-3 h-11" pending={register.isPending} onClick={() => register.mutate()}>
          {t('register')}
        </Button>
      )}
    </section>
  );
}
