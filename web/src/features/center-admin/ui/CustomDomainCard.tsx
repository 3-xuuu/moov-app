'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useId, useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type DomainState = components['schemas']['CustomDomainState'];
type Domain = components['schemas']['CustomDomainResponse'];
type CheckResult = components['schemas']['CustomDomainCheckResponse'];

const DOMAIN_KEY = ['admin', 'domain'] as const;

/**
 * Tên miền riêng của trung tâm (C5), nằm dưới "Địa chỉ app": thêm tên miền, làm theo hướng dẫn DNS (bản ghi TXT chứng minh quyền, rồi CNAME hay A trỏ về Moov), bấm "Kiểm tra", xem trạng thái.
 * Tính năng tắt ở môi trường này (api chưa có IP của VM) thì không hiện gì. Chỉ chủ trung tâm (màn Thương hiệu cũng chỉ chủ vào được).
 */
export function CustomDomainCard() {
  const t = useTranslations('centerAdmin.domain');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const hostId = useId();
  const [host, setHost] = useState('');
  const [confirmRemove, setConfirmRemove] = useState(false);
  const [lastCheck, setLastCheck] = useState<CheckResult | null>(null);
  const state = useQuery({ queryKey: DOMAIN_KEY, queryFn: () => api.get<DomainState>('/api/admin/domain') });

  const save = useMutation({
    mutationFn: (value: string) => api.put<Domain>('/api/admin/domain', { host: value }),
    onSuccess: (domain) => {
      queryClient.setQueryData<DomainState>(DOMAIN_KEY, { enabled: true, domain });
      setHost('');
      setLastCheck(null);
    },
  });
  const check = useMutation({
    mutationFn: () => api.post<CheckResult>('/api/admin/domain/check'),
    onSuccess: (result) => {
      queryClient.setQueryData<DomainState>(DOMAIN_KEY, { enabled: true, domain: result.domain });
      setLastCheck(result);
    },
  });
  const remove = useMutation({
    mutationFn: () => api.del<void>('/api/admin/domain'),
    onSuccess: () => {
      queryClient.setQueryData<DomainState>(DOMAIN_KEY, { enabled: true, domain: undefined });
      setConfirmRemove(false);
      setLastCheck(null);
    },
  });

  if (!state.data?.enabled) return null;
  const domain = state.data.domain;

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (host.trim()) save.mutate(host.trim());
  }

  return (
    <section aria-labelledby={`${hostId}-title`} className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <h2 id={`${hostId}-title`} className="text-sm font-medium">
        {t('title')}
      </h2>
      <p className="mt-1 text-xs text-muted">{t('intro')}</p>
      {save.isError ? (
        <div className="mt-3">
          <Notice tone="error">{errorText(save.error)}</Notice>
        </div>
      ) : null}

      {domain ? (
        <DomainDetails
          domain={domain}
          lastCheck={lastCheck}
          checking={check.isPending}
          checkError={check.isError ? errorText(check.error) : null}
          onCheck={() => check.mutate()}
          removing={remove.isPending}
          removeError={remove.isError ? errorText(remove.error) : null}
          confirmRemove={confirmRemove}
          onAskRemove={() => setConfirmRemove(true)}
          onCancelRemove={() => setConfirmRemove(false)}
          onRemove={() => remove.mutate()}
        />
      ) : (
        <form onSubmit={submit} className="mt-4 flex flex-wrap items-start gap-3">
          <div className="min-w-[240px] flex-1">
            <TextField label={t('host')} name="customDomain" value={host} onChange={(e) => setHost(e.target.value)} placeholder="hocvien.trungtam.vn" maxLength={253} spellCheck={false} autoCapitalize="none" hint={t('hostHint')} />
          </div>
          <Button type="submit" variant="primary" pending={save.isPending} disabled={!host.trim()} className="sm:mt-7">
            {t('add')}
          </Button>
        </form>
      )}
    </section>
  );
}

function DomainDetails(props: {
  domain: Domain;
  lastCheck: CheckResult | null;
  checking: boolean;
  checkError: string | null;
  onCheck: () => void;
  removing: boolean;
  removeError: string | null;
  confirmRemove: boolean;
  onAskRemove: () => void;
  onCancelRemove: () => void;
  onRemove: () => void;
}) {
  const t = useTranslations('centerAdmin.domain');
  const { domain, lastCheck } = props;
  const status = domain.status ?? 'PENDING';
  const host = domain.host ?? '';
  const txtName = domain.txtName ?? '';
  const txtHost = txtName.endsWith(`.${host}`) ? txtName.slice(0, -(host.length + 1)) : txtName;
  const records = [
    { key: 'txt', type: 'TXT', host: domain.apex ? txtHost : txtName, fullName: txtName, value: domain.txtValue ?? '' },
    ...(domain.apex
      ? (domain.ips ?? []).map((ip) => ({ key: `a-${ip}`, type: 'A', host: '@', fullName: host, value: ip }))
      : [{ key: 'cname', type: 'CNAME', host, fullName: host, value: domain.cnameTarget ?? '' }]),
  ];

  return (
    <div className="mt-4 flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-[var(--radius-control)] border border-border bg-raised px-3 py-2">
        <strong className="min-w-0 truncate text-base font-semibold" data-testid="custom-domain-host">
          {domain.host}
        </strong>
        <span data-testid="custom-domain-status" data-status={status} className={`flex-none rounded-full px-2.5 py-0.5 text-xs font-semibold ${status === 'VERIFIED' ? 'bg-pill-positive-bg text-positive' : status === 'LAPSED' ? 'bg-pill-negative-bg text-negative' : 'bg-raised text-muted'}`}>
          {t(`status.${status}`)}
        </span>
      </div>

      {status === 'VERIFIED' ? (
        <Notice tone="success">{t('verifiedNote', { host: domain.host ?? '' })}</Notice>
      ) : (
        <>
          {status === 'LAPSED' ? <Notice tone="warning">{t('lapsedNote')}</Notice> : null}
          <p className="text-sm">{t('stepsIntro')}</p>
          <p className="rounded-[var(--radius-control)] bg-raised px-3 py-2 text-sm">{domain.apex ? t('rootHostHint', { host, txtHost }) : t('subdomainHostHint')}</p>
          <div className="overflow-x-auto">
            <table className="w-full table-fixed border-collapse text-left text-sm">
              <thead>
                <tr className="text-xs text-muted">
                  <th className="w-16 py-1 pr-3 font-medium">{t('recordType')}</th>
                  <th className="w-[40%] py-1 pr-3 font-medium">{t(domain.apex ? 'recordHost' : 'recordName')}</th>
                  <th className="py-1 font-medium">{t('recordValue')}</th>
                </tr>
              </thead>
              <tbody>
                {records.map((record) => (
                  <tr key={record.key} className="border-t border-border align-top">
                    <td className="py-2 pr-3 font-semibold">{record.type}</td>
                    <td className="py-2 pr-3 text-xs">
                      <code className="break-all">{record.host}</code>
                      {domain.apex ? <span className="mt-1 block break-words text-muted">{t('checkedName', { name: record.fullName })}</span> : null}
                    </td>
                    <td className="py-2 break-all font-mono text-xs">{record.value}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p className="text-xs text-muted">{t('txtInputHint')} {domain.apex ? null : t('cnameHint')}</p>
        </>
      )}
      <p className="text-xs text-muted">{t('keepTxt')}</p>

      {lastCheck && status !== 'VERIFIED' ? (
        <ul className="flex flex-col gap-1 text-sm" aria-label={t('checkResult')} aria-live="polite">
          <li>{lastCheck.txtOk ? t('txtOk') : t('txtMissing', { name: txtName })}</li>
          <li>{lastCheck.pointsOk ? t('pointsOk') : t('pointsMissing', { host })}</li>
        </ul>
      ) : null}
      {props.checkError ? <Notice tone="error">{props.checkError}</Notice> : null}
      {props.removeError ? <Notice tone="error">{props.removeError}</Notice> : null}

      <div className="flex flex-wrap items-center gap-3">
        <Button variant="primary" pending={props.checking} onClick={props.onCheck}>
          {status === 'VERIFIED' ? t('recheck') : t('check')}
        </Button>
        {props.confirmRemove ? (
          <>
            <span className="text-sm">{t('removeAsk')}</span>
            <Button variant="danger" pending={props.removing} onClick={props.onRemove}>
              {t('removeYes')}
            </Button>
            <Button variant="ghost" onClick={props.onCancelRemove}>
              {t('removeNo')}
            </Button>
          </>
        ) : (
          <Button variant="ghost" onClick={props.onAskRemove}>
            {t('remove')}
          </Button>
        )}
      </div>
      <p className="text-xs text-muted">{t('studentsNote')}</p>
    </div>
  );
}
