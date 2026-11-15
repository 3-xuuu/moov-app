'use client';

import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRef, useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { CheckIcon, ChevronRightIcon, PlusIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { signed } from './queries';

type Entry = components['schemas']['EntryView'];
type Mode = 'ADD' | 'SUBTRACT';

const MAX = 1_000_000;

/**
 * Cộng / trừ credit tay (Figma V6-10). Lý do vào sổ của trung tâm: chủ trung tâm THẤY lý do này ở màn Ví, người thao tác
 * ghi là "Moov" (chủ dự án chốt 15/11), nên form nói rõ điều đó.
 *
 * `requestId` gắn với nội dung (số, lý do), nhớ cho MỌI nội dung đã gửi tới khi ghi thành công: gửi lại một nội dung đã
 * gửi (bấm đúp, mạng lỗi, kể cả sửa rồi sửa về như cũ) dùng lại đúng id nên api chỉ ghi sổ một lần; nội dung mới thì id
 * mới (api trả 409 nếu cùng id khác nội dung). Sinh lúc bấm gửi, không lúc render.
 */
export function CreditPanel({ centerId, balance }: { centerId: string; balance: number }) {
  const t = useTranslations('moovAdmin.center.credit');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [mode, setMode] = useState<Mode>('ADD');
  const [amount, setAmount] = useState('');
  const [note, setNote] = useState('');
  const [posted, setPosted] = useState<string | null>(null);
  const requestIds = useRef(new Map<string, string>());

  const adjust = useMutation({
    mutationFn: (body: { delta: number; note: string; requestId: string }) =>
      api.post<Entry>(`/api/moov-admin/centers/${encodeURIComponent(centerId)}/credit-adjustments`, body),
    onSuccess: (entry) => {
      requestIds.current.clear();
      setAmount('');
      setNote('');
      setPosted(t('posted', { delta: signed(entry.delta ?? 0, format.number), balance: format.number(entry.balanceAfter ?? 0) }));
      void queryClient.invalidateQueries({ queryKey: ['moov-admin'] });
    },
  });

  const credits = Number(amount);
  const valid = Number.isInteger(credits) && credits >= 1 && credits <= MAX;

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!valid) return;
    const delta = mode === 'ADD' ? credits : -credits;
    const trimmed = note.trim();
    const key = `${delta}:${trimmed}`;
    const requestId = requestIds.current.get(key) ?? crypto.randomUUID();
    requestIds.current.set(key, requestId);
    setPosted(null);
    adjust.mutate({ delta, note: trimmed, requestId });
  }

  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5" aria-labelledby="credit-adjust">
      <div className="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
        <h2 id="credit-adjust" className="text-base font-semibold">
          {t('title')}
        </h2>
        <Link href={`/moov-admin/topups?center=${encodeURIComponent(centerId)}`} className="inline-flex items-center gap-1 text-sm font-medium whitespace-nowrap text-accent-ink hover:underline">
          {t('orders')}
          <ChevronRightIcon />
        </Link>
      </div>

      <form onSubmit={submit} className="mt-4 flex flex-col gap-4">
        <div className="flex flex-wrap items-end justify-between gap-3">
          <div>
            <p className="text-[13px] text-muted">{t('balance')}</p>
            <p className="num text-[28px] leading-9 font-bold">{format.number(balance)}</p>
          </div>
          <fieldset className="flex rounded-[var(--radius-control)] bg-raised p-1">
            <legend className="sr-only">{t('mode')}</legend>
            {(['ADD', 'SUBTRACT'] as const).map((value) => (
              <label
                key={value}
                className={`inline-flex h-9 cursor-pointer items-center gap-1.5 rounded-[6px] px-3.5 text-sm font-medium has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-accent ${
                  mode === value ? 'bg-surface text-ink shadow-sm' : 'text-muted hover:text-ink'
                }`}
              >
                <input type="radio" name="mode" value={value} checked={mode === value} onChange={() => setMode(value)} className="sr-only" />
                {value === 'ADD' ? <PlusIcon /> : <span aria-hidden="true">−</span>}
                {t(value === 'ADD' ? 'add' : 'subtract')}
              </label>
            ))}
          </fieldset>
        </div>

        <div className="grid gap-4 sm:grid-cols-[150px_minmax(0,1fr)]">
          <TextField
            label={t('amount')}
            name="credits"
            type="number"
            inputMode="numeric"
            step={1}
            min={1}
            max={MAX}
            required
            value={amount}
            onChange={(event) => setAmount(event.target.value)}
          />
          <TextField
            label={t('note')}
            name="note"
            minLength={3}
            maxLength={500}
            required
            value={note}
            onChange={(event) => setNote(event.target.value)}
            hint={t('noteHint')}
          />
        </div>
        <p className="text-[13px] text-muted">{t('once')}</p>

        {adjust.isError ? <Notice tone="error">{errorText(adjust.error)}</Notice> : null}
        {posted ? <Notice tone="success">{posted}</Notice> : null}

        <Button type="submit" variant="primary" pending={adjust.isPending} className="self-end">
          <CheckIcon />
          {valid
            ? t(mode === 'ADD' ? 'submitAdd' : 'submitSubtract', { credits: format.number(credits) })
            : t(mode === 'ADD' ? 'submitAddEmpty' : 'submitSubtractEmpty')}
        </Button>
      </form>
    </section>
  );
}
