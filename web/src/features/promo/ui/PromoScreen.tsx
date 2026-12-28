'use client';

import { useFormatter, useLocale, useTranslations } from 'next-intl';
import { useState } from 'react';
import { htmlLang } from '@/i18n/config';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { AlertIcon, PlusIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useNow } from '@/shared/useNow';
import { PROMO_PAGE_SIZE, usePromoChange, usePromos, type Promo, type PromoArea } from '../queries';
import { useCenterTargets, useProductTargets } from '../targets';
import { usePromoSentence } from '../terms';
import { PromoFormDialog } from './PromoFormDialog';

const TONE = { ACTIVE: 'positive', OFF: 'neutral', SCHEDULED: 'warning', EXPIRED: 'neutral', USED_UP: 'warning' } as const;

/** Cùng thứ tự xét với api. Chưa biết giờ (server render) thì không đoán hết hạn hay chưa tới ngày. */
function statusOf(promo: Promo, now: number | null): keyof typeof TONE {
  if (!promo.active) return 'OFF';
  if (now !== null && promo.endsAt && Date.parse(promo.endsAt) <= now) return 'EXPIRED';
  if (now !== null && promo.startsAt && Date.parse(promo.startsAt) > now) return 'SCHEDULED';
  if (promo.maxUses != null && (promo.usedCount ?? 0) >= promo.maxUses) return 'USED_UP';
  return 'ACTIVE';
}

/**
 * Mã giảm giá, chung cho Moov admin (nạp code, Kim cương) và chủ trung tâm (đơn mua khoá). Mức giảm không sửa được sau khi tạo; mã đã có lượt chỉ tắt, không xoá.
 */
export function PromoScreen({ area }: { area: PromoArea }) {
  const t = useTranslations('promo');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const format = useFormatter();
  const locale = useLocale();
  const now = useNow();
  const sentence = usePromoSentence();
  const [page, setPage] = useState(0);
  const promos = usePromos(area, page);
  const change = usePromoChange(area);
  const [editing, setEditing] = useState<Promo | 'new' | null>(null);
  const [deleting, setDeleting] = useState<Promo | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const rows = promos.data?.items ?? [];
  const total = promos.data?.total ?? 0;
  const targeted = rows.some((p) => (p.targetIds?.length ?? 0) > 0);
  const centers = useCenterTargets('', area === 'moov' && targeted);
  const products = useProductTargets(area === 'center' && targeted);
  const known = new Map((area === 'moov' ? centers.data : products.data)?.map((x) => [x.id, x.label]));

  function targetsText(promo: Promo): string {
    const ids = promo.targetIds ?? [];
    if (promo.scope === 'STUDENT_AI') return t('targets.allBuyers');
    const center = promo.scope === 'CENTER_CREDIT';
    if (ids.length === 0) return center ? t('targets.allCenters') : t('targets.allProducts');
    const names = ids.map((id) => known.get(id)).filter((name): name is string => !!name);
    if (names.length === ids.length && ids.length <= 3) return t('targets.only', { names: names.join(', ') });
    return center ? t('targets.centers', { count: ids.length }) : t('targets.products', { count: ids.length });
  }

  const stamp = (iso: string) => format.dateTime(new Date(iso), { dateStyle: 'medium', timeStyle: 'short' });
  function windowText(promo: Promo): string {
    if (promo.startsAt && promo.endsAt) return t('window.both', { from: stamp(promo.startsAt), to: stamp(promo.endsAt) });
    if (promo.startsAt) return t('window.from', { from: stamp(promo.startsAt) });
    if (promo.endsAt) return t('window.until', { to: stamp(promo.endsAt) });
    return t('window.always');
  }

  function toggle(promo: Promo) {
    setNotice(null);
    change.mutate(
      { kind: 'update', id: promo.id ?? '', body: { active: !promo.active } },
      { onSuccess: () => setNotice(promo.active ? t('notice.off', { code: promo.code ?? '' }) : t('notice.on', { code: promo.code ?? '' })) },
    );
  }

  return (
    // Khu Moov admin khai `lang="en"` cho chữ chỉ có vi, en; chữ của màn này đủ sáu ngôn ngữ nên khai lại.
    <div lang={area === 'moov' ? htmlLang(locale) : undefined} className="flex flex-col gap-4 [&_button:not([role=switch])]:min-h-11">
      {area === 'moov' ? <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1> : null}
      <div className="flex flex-wrap items-start justify-between gap-3">
        <p className="max-w-[640px] text-sm text-muted">{area === 'moov' ? t('subtitle.moov') : t('subtitle.center')}</p>
        <Button
          variant="primary"
          onClick={() => {
            setNotice(null);
            change.reset();
            setEditing('new');
          }}
        >
          <PlusIcon />
          {t('new')}
        </Button>
      </div>
      {notice ? <Notice tone="success">{notice}</Notice> : null}
      {change.isError && !deleting && !editing ? <Notice tone="error">{errorText(change.error)}</Notice> : null}

      {promos.isPending ? (
        <p role="status" className="text-sm text-muted">
          {tCommon('loading')}
        </p>
      ) : promos.isError ? (
        <div className="flex flex-col items-start gap-3">
          <Notice tone="error">{errorText(promos.error)}</Notice>
          <Button onClick={() => promos.refetch()}>{tCommon('retry')}</Button>
        </div>
      ) : total === 0 ? (
        <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-6 text-sm text-muted">{t('empty')}</p>
      ) : (
        <ul className="flex flex-col gap-3">
          {rows.map((p) => {
            const status = statusOf(p, now);
            const code = p.code ?? '';
            return (
              <li key={p.id} className="flex flex-wrap items-start gap-x-6 gap-y-3 rounded-[var(--radius-card)] border border-control bg-surface px-4 py-3">
                <div className="min-w-0 flex-1 basis-64">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="num font-mono text-base font-bold break-all">{code}</span>
                    <StatusPill tone={TONE[status]}>{t(`status.${status}`)}</StatusPill>
                  </div>
                  {p.name ? <p className="text-sm break-words text-muted">{p.name}</p> : null}
                  <p className="num mt-1 text-[15px] font-medium">{sentence(p)}</p>
                  <p className="mt-1 text-sm break-words text-muted">
                    {t(`scope.${p.scope as 'COURSE'}`)} · {targetsText(p)}
                  </p>
                  <p className="num text-sm text-muted">{windowText(p)}</p>
                  <p className="num text-sm text-muted">
                    {p.maxUses != null ? t('uses.of', { used: p.usedCount ?? 0, max: p.maxUses }) : t('uses.count', { used: p.usedCount ?? 0 })}
                    {' · '}
                    {p.maxUsesPerBuyer != null ? t('uses.perBuyer', { count: p.maxUsesPerBuyer }) : t('uses.perBuyerAny')}
                  </p>
                </div>
                <div className="flex flex-wrap gap-2">
                  <Button
                    aria-label={p.active ? t('turnOffCode', { code }) : t('turnOnCode', { code })}
                    pending={change.isPending && change.variables?.kind === 'update' && change.variables.id === p.id}
                    disabled={change.isPending}
                    onClick={() => toggle(p)}
                  >
                    {p.active ? t('turnOff') : t('turnOn')}
                  </Button>
                  <Button
                    aria-label={t('editCode', { code })}
                    onClick={() => {
                      setNotice(null);
                      change.reset();
                      setEditing(p);
                    }}
                  >
                    {t('edit')}
                  </Button>
                  {(p.usedCount ?? 0) === 0 ? (
                    <Button
                      variant="danger"
                      aria-label={t('deleteCode', { code })}
                      onClick={() => {
                        setNotice(null);
                        change.reset();
                        setDeleting(p);
                      }}
                    >
                      {t('delete')}
                    </Button>
                  ) : null}
                </div>
              </li>
            );
          })}
        </ul>
      )}

      {total > PROMO_PAGE_SIZE || page > 0 ? (
        <div className="flex flex-wrap items-center justify-between gap-3">
          <span className="num text-sm text-muted">{rows.length > 0 ? t('range', { from: page * PROMO_PAGE_SIZE + 1, to: page * PROMO_PAGE_SIZE + rows.length, total }) : ''}</span>
          <span className="flex gap-2">
            <Button disabled={page === 0 || promos.isFetching} onClick={() => setPage(page - 1)}>
              {t('prev')}
            </Button>
            <Button disabled={(page + 1) * PROMO_PAGE_SIZE >= total || promos.isFetching} onClick={() => setPage(page + 1)}>
              {t('next')}
            </Button>
          </span>
        </div>
      ) : null}

      {editing ? (
        <PromoFormDialog
          area={area}
          promo={editing === 'new' ? null : editing}
          targetNames={editing === 'new' ? '' : targetsText(editing)}
          onClose={() => setEditing(null)}
          onSaved={(code) => {
            setNotice(editing === 'new' ? t('notice.created', { code }) : t('notice.saved', { code }));
            setEditing(null);
          }}
        />
      ) : null}
      {deleting ? (
        <ConfirmDialog
          title={t('deleteTitle')}
          icon={<AlertIcon />}
          subtitle={deleting.code}
          confirmLabel={t('delete')}
          cancelLabel={t('form.cancel')}
          pending={change.isPending}
          error={change.isError ? errorText(change.error) : null}
          onCancel={() => {
            change.reset();
            setDeleting(null);
          }}
          onConfirm={() =>
            change.mutate(
              { kind: 'delete', id: deleting.id ?? '' },
              {
                onSuccess: () => {
                  setNotice(t('notice.deleted', { code: deleting.code ?? '' }));
                  // Xoá mục cuối của trang thì lùi một trang.
                  if (rows.length === 1 && page > 0) setPage(page - 1);
                  setDeleting(null);
                },
              },
            )
          }
        >
          <p className="text-sm">{t('deleteBody')}</p>
        </ConfirmDialog>
      ) : null}
    </div>
  );
}
