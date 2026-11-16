'use client';

import { useInfiniteQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Member = components['schemas']['Member'];
type MemberPage = components['schemas']['PageResponseMember'];

const PAGE_SIZE = 50;
const MEMBERS_KEY = ['admin', 'members'] as const;

/**
 * Giáo viên của trung tâm (chỉ chủ trung tâm). Câu hỏi của màn hình: ai đang dạy, ai chưa nhận lời mời. Việc hay làm
 * nhất (mời giáo viên) là nút chính ở hàng tiêu đề.
 */
export function TeachersScreen() {
  const t = useTranslations('centerAdmin.teachers');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [inviting, setInviting] = useState(false);
  const [sentCount, setSentCount] = useState(0);
  const [notice, setNotice] = useState<string | null>(null);

  const members = useInfiniteQuery({
    queryKey: MEMBERS_KEY,
    queryFn: ({ pageParam }) => api.get<MemberPage>('/api/admin/members', { page: pageParam, size: PAGE_SIZE }),
    initialPageParam: 0,
    getNextPageParam: (last) => {
      const page = last.page ?? 0;
      return (page + 1) * PAGE_SIZE < (last.total ?? 0) ? page + 1 : undefined;
    },
  });

  const rows = members.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const total = members.data?.pages[0]?.total ?? 0;
  const allLoaded = rows.length === total;
  const done = () => queryClient.invalidateQueries({ queryKey: MEMBERS_KEY });

  return (
    <div className="max-w-[1120px]">
      <div className="flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
        <div className="min-w-0">
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
          {/* Số đếm tính từ chính các dòng đang hiện, nên chỉ hiện khi đã tải hết. */}
          {members.isSuccess && allLoaded ? (
            <p className="mt-1 text-sm text-muted">
              {t('summary', {
                active: rows.filter((m) => m.role === 'TEACHER' && m.status === 'ACTIVE').length,
                invited: rows.filter((m) => m.status === 'INVITED').length,
              })}
            </p>
          ) : null}
        </div>
        {/* Màn hình rộng: form mời luôn hiện ở cột phải, không cần nút mở. */}
        {inviting ? null : (
          <Button variant="primary" className="lg:hidden" onClick={() => setInviting(true)}>
            {t('invite')}
          </Button>
        )}
      </div>

      <div className="mt-6 grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_320px]">
        <div className={`lg:order-2 ${inviting ? 'block' : 'hidden lg:block'}`}>
          <InviteForm
            // Gửi xong thì dựng lại form để xoá các ô đã nhập.
            key={sentCount}
            onCancel={() => setInviting(false)}
            onSent={(email) => {
              setInviting(false);
              setSentCount((n) => n + 1);
              setNotice(t('sent', { email }));
              void done();
            }}
          />
        </div>

        <div className="flex min-w-0 flex-col gap-4">
        {notice ? <Notice tone="success">{notice}</Notice> : null}

        {members.isPending ? (
          <MembersSkeleton />
        ) : members.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(members.error)}</Notice>
            <Button onClick={() => members.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : (
          <>
            <MembersTable
              rows={rows}
              onChanged={(message) => {
                setNotice(message);
                void done();
              }}
            />
            {/* Mới chỉ có chủ trung tâm: khung bảng giữ nguyên, thêm một câu chỉ việc tiếp theo. */}
            {rows.every((m) => m.role === 'OWNER') ? (
              <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('empty')}</p>
            ) : null}
          </>
        )}

        {members.hasNextPage ? (
          <div className="flex items-center justify-between">
            <span className="num text-sm text-muted">{t('shown', { shown: rows.length, total })}</span>
            <Button onClick={() => members.fetchNextPage()} pending={members.isFetchingNextPage}>
              {t('loadMore')}
            </Button>
          </div>
        ) : null}
        </div>
      </div>
    </div>
  );
}

function InviteForm({ onCancel, onSent }: { onCancel: () => void; onSent: (email: string) => void }) {
  const t = useTranslations('centerAdmin.teachers');
  const errorText = useErrorMessage();
  const invite = useMutation({
    mutationFn: (body: { email: string; fullName: string }) => api.post<Member>('/api/admin/members', body),
    onSuccess: (_member, body) => onSent(body.email),
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    invite.mutate({ email: String(form.get('email')).trim(), fullName: String(form.get('fullName')).trim() });
  }

  return (
    <form onSubmit={submit} className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <h2 className="text-base font-semibold">{t('invite')}</h2>
      <p className="mt-1 text-sm text-muted">{t('inviteHint')}</p>
      {invite.isError ? (
        <div className="mt-4">
          <Notice tone="error">{errorText(invite.error)}</Notice>
        </div>
      ) : null}
      <div className="mt-4 grid gap-4">
        <TextField label={t('email')} name="email" type="email" inputMode="email" autoComplete="off" maxLength={254} required />
        <TextField label={t('fullName')} name="fullName" autoComplete="off" minLength={2} maxLength={120} required hint={t('fullNameHint')} />
      </div>
      <div className="mt-4 flex justify-end gap-2">
        <Button variant="ghost" className="lg:hidden" onClick={onCancel}>
          {t('cancel')}
        </Button>
        <Button type="submit" variant="primary" pending={invite.isPending}>
          {t('send')}
        </Button>
      </div>
    </form>
  );
}

function MembersTable({ rows, onChanged }: { rows: Member[]; onChanged: (message: string) => void }) {
  const t = useTranslations('centerAdmin.teachers');
  return (
    <table className="w-full table-fixed border-collapse text-sm">
      <thead>
        <tr className="h-9 text-left text-xs text-muted">
          <th scope="col" className="font-normal">{t('person')}</th>
          <th scope="col" className="hidden w-[160px] font-normal sm:table-cell">{t('state')}</th>
          <th scope="col" className="hidden w-[112px] pr-3 text-right font-normal md:table-cell">{t('since')}</th>
          <th scope="col" className="w-[132px] sm:w-[220px]">
            <span className="sr-only">{t('remove')}</span>
          </th>
        </tr>
      </thead>
      <tbody>
        {rows.map((member) => (
          <MemberRow key={member.staffUserId} member={member} onChanged={onChanged} />
        ))}
      </tbody>
    </table>
  );
}

function MemberRow({ member, onChanged }: { member: Member; onChanged: (message: string) => void }) {
  const t = useTranslations('centerAdmin.teachers');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const [confirming, setConfirming] = useState(false);
  const email = member.email ?? '';
  const who = member.fullName ?? email;
  const since = member.joinedAt ?? member.invitedAt;

  const remove = useMutation({
    mutationFn: () => api.del<void>(`/api/admin/members/${member.staffUserId}`),
    onSuccess: () => {
      setConfirming(false);
      onChanged(t('removed', { who }));
    },
  });
  // Mời lại cần họ tên vì api bắt buộc trường này; tài khoản đã có từ lần mời trước nên api giữ nguyên tên thật của họ. Chưa có tên
  // thì gửi một tên chung: api từ chối tên chứa email hay số (tên hiện trong email gửi từ địa chỉ của Moov).
  const resend = useMutation({
    mutationFn: () => api.post<Member>('/api/admin/members', { email, fullName: member.fullName ?? t('resendName') }),
    onSuccess: () => onChanged(t('resent', { email })),
  });

  const isOwner = member.role === 'OWNER';
  const pill = isOwner ? (
    <StatusPill tone="accent">{t('owner')}</StatusPill>
  ) : member.status === 'ACTIVE' ? (
    <StatusPill tone="positive">{t('status.ACTIVE')}</StatusPill>
  ) : member.status === 'INVITED' ? (
    <StatusPill tone="warning">{t('status.INVITED')}</StatusPill>
  ) : (
    <StatusPill tone="neutral">{t('status.DISABLED')}</StatusPill>
  );
  const sinceText = since ? format.dateTime(new Date(since), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '—';
  const error = remove.error ?? resend.error;

  return (
    <>
      <tr className="border-t border-rule align-middle">
        <td className="py-3 pr-3">
          <span className={`block truncate ${member.fullName ? 'font-medium' : 'text-muted'}`}>{member.fullName ?? t('nameHidden')}</span>
          <span className="block truncate text-[13px] text-muted">{email}</span>
          {/* Điện thoại: trạng thái và ngày xuống dòng hai, không bị bỏ. */}
          <span className="mt-1.5 flex items-center gap-2 sm:hidden">
            {pill}
            <span className="num text-[13px] text-muted">{sinceText}</span>
          </span>
        </td>
        <td className="hidden py-3 pr-3 sm:table-cell">{pill}</td>
        <td className="num hidden py-3 pr-3 text-right text-muted md:table-cell">{sinceText}</td>
        <td className="py-3 text-right">
          {isOwner ? null : (
            <span className="inline-flex flex-wrap justify-end gap-1">
              {member.status !== 'ACTIVE' ? (
                <Button variant="ghost" className="h-9 px-2.5" pending={resend.isPending} onClick={() => resend.mutate()}>
                  {member.status === 'INVITED' ? t('resend') : t('reinvite')}
                </Button>
              ) : null}
              {/* Nút Gỡ chữ thường, không đỏ: đỏ dành cho bước xác nhận, không lặp ở mọi dòng. */}
              {member.status !== 'DISABLED' ? (
                <Button variant="ghost" className="h-9 px-2.5" onClick={() => setConfirming(true)} aria-expanded={confirming}>
                  {t('remove')}
                </Button>
              ) : null}
            </span>
          )}
        </td>
      </tr>
      {confirming || error ? (
        <tr>
          <td colSpan={4} className="pb-3">
            <div className="flex flex-col gap-3 rounded-[var(--radius-card)] bg-pill-negative-bg p-4 text-pill-negative-ink sm:flex-row sm:items-center">
              <p className="flex-1 text-sm" role={error ? 'alert' : undefined}>
                {error ? errorText(error) : t('removeConfirm', { who })}
              </p>
              {confirming ? (
                <span className="flex gap-2">
                  <Button variant="ghost" onClick={() => setConfirming(false)}>
                    {t('cancel')}
                  </Button>
                  <Button variant="danger" pending={remove.isPending} onClick={() => remove.mutate()}>
                    {t('removeYes')}
                  </Button>
                </span>
              ) : null}
            </div>
          </td>
        </tr>
      ) : null}
    </>
  );
}

/** Đang tải: đúng khung của bảng, mỗi giá trị là một vạch xám đúng cỡ, không nhấp nháy. */
function MembersSkeleton() {
  return (
    <div aria-hidden="true" className="flex flex-col">
      {[0, 1, 2].map((i) => (
        <div key={i} className="flex h-[61px] items-center gap-4 border-t border-rule">
          <span className="h-4 w-40 rounded bg-raised" />
          <span className="ml-auto h-4 w-20 rounded bg-raised" />
        </div>
      ))}
    </div>
  );
}
