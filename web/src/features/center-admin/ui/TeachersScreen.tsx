'use client';

import { useInfiniteQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { FormDialog } from '@/shared/ui/FormDialog';
import { AlertIcon, MailIcon, UserPlusIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { initials } from '@/shared/initials';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useNow } from '@/shared/useNow';

type Member = components['schemas']['Member'];
type MemberPage = components['schemas']['PageResponseMember'];

const PAGE_SIZE = 50;
const MEMBERS_KEY = ['admin', 'members'] as const;

/** Màu nền avatar theo người, bằng token dùng chung của khu quản trị (không dùng màu `site-*` của trang công khai): cùng một người luôn cùng màu. */
const AVATAR_TONES = ['bg-accent', 'bg-positive', 'bg-pill-warning-ink'] as const;

function avatarTone(id: string): string {
  let sum = 0;
  for (const char of id) sum += char.charCodeAt(0);
  return AVATAR_TONES[sum % AVATAR_TONES.length];
}

/**
 * Giáo viên của trung tâm (chỉ chủ trung tâm, Figma V5-12). Câu hỏi của màn hình: ai đang dạy, ai chưa nhận lời mời. Việc hay làm
 * nhất (mời giáo viên) là nút chính ở hàng tiêu đề, mở hộp thoại.
 */
export function TeachersScreen() {
  const t = useTranslations('centerAdmin.teachers');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [inviting, setInviting] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [problem, setProblem] = useState<string | null>(null);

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
  const done = () => queryClient.invalidateQueries({ queryKey: MEMBERS_KEY });

  return (
    <div>
      <div className="flex flex-wrap items-start justify-between gap-x-6 gap-y-3">
        <div className="min-w-0">
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
          <p className="mt-1 max-w-[640px] text-sm text-muted">{t('subtitle')}</p>
        </div>
        <Button variant="primary" onClick={() => setInviting(true)}>
          <UserPlusIcon />
          {t('invite')}
        </Button>
      </div>

      {inviting ? (
        <InviteDialog
          onCancel={() => setInviting(false)}
          onSent={(email) => {
            setInviting(false);
            setNotice(t('sent', { email }));
            void done();
          }}
        />
      ) : null}

      <div className="mt-6 flex min-w-0 flex-col gap-4">
        {notice ? <Notice tone="success">{notice}</Notice> : null}
        {problem ? <Notice tone="error">{problem}</Notice> : null}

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
                setProblem(null);
                void done();
              }}
              onFailed={(message) => {
                setNotice(null);
                setProblem(message);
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
  );
}

/** Hộp thoại mời. Gửi xong thì cha bỏ hộp khỏi cây (mở lần sau là form trống); lỗi hiện trong hộp. */
function InviteDialog({ onCancel, onSent }: { onCancel: () => void; onSent: (email: string) => void }) {
  const t = useTranslations('centerAdmin.teachers');
  const errorText = useErrorMessage();
  const invite = useMutation({
    mutationFn: (body: { email: string; fullName: string }) => api.post<Member>('/api/admin/members', body),
    onSuccess: (_member, body) => onSent(body.email),
  });

  return (
    <FormDialog
      title={t('invite')}
      icon={<UserPlusIcon />}
      description={t('inviteDescription')}
      hint={t('inviteLimit')}
      submitIcon={<MailIcon />}
      submitLabel={t('send')}
      cancelLabel={t('cancel')}
      pending={invite.isPending}
      error={invite.isError ? errorText(invite.error) : null}
      onSubmit={(form) => invite.mutate({ email: String(form.get('email')).trim(), fullName: String(form.get('fullName')).trim() })}
      onCancel={onCancel}
    >
      <TextField label={t('fullName')} name="fullName" autoComplete="off" minLength={2} maxLength={120} required autoFocus hint={t('fullNameHint')} />
      <TextField label={t('email')} name="email" type="email" inputMode="email" autoComplete="off" maxLength={254} required />
    </FormDialog>
  );
}

function MembersTable({ rows, onChanged, onFailed }: { rows: Member[]; onChanged: (message: string) => void; onFailed: (message: string) => void }) {
  const t = useTranslations('centerAdmin.teachers');
  return (
    <div className="overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface">
      <table className="w-full table-fixed border-collapse text-sm">
        <thead>
          <tr className="h-10 border-b border-border bg-raised text-left text-xs font-semibold tracking-wide text-muted uppercase">
            <th scope="col" className="px-4 font-semibold">{t('person')}</th>
            <th scope="col" className="hidden w-[150px] font-semibold md:table-cell">{t('role')}</th>
            <th scope="col" className="hidden w-[190px] font-semibold sm:table-cell">{t('state')}</th>
            <th scope="col" className="w-[132px] pr-4 text-right font-semibold sm:w-[250px]">{t('actions')}</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((member) => (
            <MemberRow key={member.staffUserId} member={member} onChanged={onChanged} onFailed={onFailed} />
          ))}
        </tbody>
      </table>
    </div>
  );
}

function MemberRow({ member, onChanged, onFailed }: { member: Member; onChanged: (message: string) => void; onFailed: (message: string) => void }) {
  const t = useTranslations('centerAdmin.teachers');
  const errorText = useErrorMessage();
  const [confirming, setConfirming] = useState(false);
  const email = member.email ?? '';
  const who = member.fullName ?? email;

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
    onError: (error) => onFailed(errorText(error)),
  });

  const isOwner = member.role === 'OWNER';
  const pill =
    member.status === 'ACTIVE' ? (
      <StatusPill tone="positive">{t('status.ACTIVE')}</StatusPill>
    ) : member.status === 'INVITED' ? (
      <InvitePill expiresAt={member.inviteExpiresAt} />
    ) : (
      <StatusPill tone="neutral">{t('status.DISABLED')}</StatusPill>
    );
  const initial = member.fullName ? initials(member.fullName, 'last') : '?';

  return (
    <>
      <tr className="border-t border-rule align-middle first:border-t-0">
        <td className="px-4 py-3">
          <span className="flex items-center gap-3">
            <span
              aria-hidden="true"
              className={`grid size-9 flex-none place-items-center rounded-full text-xs font-bold ${member.fullName ? `${avatarTone(member.staffUserId ?? email)} text-white` : 'bg-raised text-muted'}`}
            >
              {initial}
            </span>
            <span className="min-w-0">
              <span className={`block truncate ${member.fullName ? 'font-semibold' : 'text-muted'}`}>{member.fullName ?? t('nameHidden')}</span>
              <span className="block truncate text-[13px] text-muted">{email}</span>
              {/* Điện thoại: vai trò và trạng thái xuống dòng hai, không bị bỏ. */}
              <span className="mt-1.5 flex flex-wrap items-center gap-2 sm:hidden">
                {pill}
                <span className="text-[13px] text-muted">{isOwner ? t('owner') : t('roleTeacher')}</span>
              </span>
            </span>
          </span>
        </td>
        <td className="hidden py-3 pr-3 md:table-cell">{isOwner ? t('owner') : t('roleTeacher')}</td>
        <td className="hidden py-3 pr-3 sm:table-cell">{pill}</td>
        <td className="py-3 pr-4 text-right">
          {/* Hộp xác nhận nằm trong ô cho đúng HTML (<dialog> không đứng trực tiếp trong <tbody>); nó hiện ở lớp trên cùng. */}
          {confirming ? (
            <ConfirmDialog
              title={t('removeTitle', { who })}
              icon={<AlertIcon />}
              confirmLabel={t('removeYes')}
              cancelLabel={t('cancel')}
              pending={remove.isPending}
              error={remove.isError ? errorText(remove.error) : null}
              onConfirm={() => remove.mutate()}
              onCancel={() => setConfirming(false)}
            >
              <p>{t('removeBody')}</p>
            </ConfirmDialog>
          ) : null}
          {isOwner ? (
            <span className="text-[13px] text-muted">{t('cannotRemove')}</span>
          ) : (
            <span className="inline-flex flex-wrap justify-end gap-2">
              {member.status !== 'ACTIVE' ? (
                <Button className="h-9 px-3 whitespace-nowrap" pending={resend.isPending} aria-label={member.status === 'INVITED' ? t('resend') : t('reinvite')} onClick={() => resend.mutate()}>
                  {member.status === 'INVITED' ? (
                    <>
                      <MailIcon />
                      {/* Điện thoại: cột thao tác hẹp, chữ ngắn để nút không xuống hai dòng; tên truy cập vẫn đầy đủ (aria-label). */}
                      <span className="sm:hidden">{t('resendShort')}</span>
                      <span className="hidden sm:inline">{t('resend')}</span>
                    </>
                  ) : (
                    t('reinvite')
                  )}
                </Button>
              ) : null}
              {member.status !== 'DISABLED' ? (
                <Button variant="danger" className="h-9 px-3" onClick={() => setConfirming(true)} aria-expanded={confirming}>
                  {t('remove')}
                </Button>
              ) : null}
            </span>
          )}
        </td>
      </tr>
    </>
  );
}

/**
 * dd/mm như Figma (Intl của tiếng Việt ra "25-11"), theo lịch của trình duyệt như các ngày khác trong app. Có năm khi khác năm
 * hiện tại: một link hết hạn từ năm ngoái không được trông như vừa hết hạn.
 */
function shortDate(iso: string, now: number): string {
  const date = new Date(iso);
  const dayMonth = `${String(date.getDate()).padStart(2, '0')}/${String(date.getMonth() + 1).padStart(2, '0')}`;
  return date.getFullYear() === new Date(now).getFullYear() ? dayMonth : `${dayMonth}/${date.getFullYear()}`;
}

/**
 * Trạng thái của người đang chờ nhận lời mời. Chỉ dòng này cần giờ hiện tại, nên chỉ nó đăng ký `useNow`. Giờ còn null (render ở
 * server, lần hydrate đầu): hiện nhãn trung tính không kèm ngày, đừng đoán còn hạn hay đã hết rồi đổi màu sau.
 */
function InvitePill({ expiresAt }: { expiresAt?: string }) {
  const t = useTranslations('centerAdmin.teachers');
  const now = useNow();
  if (!expiresAt || now === null) return <StatusPill tone="neutral">{t('status.INVITED')}</StatusPill>;
  return new Date(expiresAt).getTime() <= now ? (
    <StatusPill tone="negative">{t('pendingExpired', { date: shortDate(expiresAt, now) })}</StatusPill>
  ) : (
    <StatusPill tone="warning">{t('pending', { date: shortDate(expiresAt, now) })}</StatusPill>
  );
}

/** Đang tải: đúng khung của bảng, mỗi giá trị là một vạch xám đúng cỡ, không nhấp nháy. */
function MembersSkeleton() {
  return (
    <div aria-hidden="true" className="flex flex-col overflow-hidden rounded-[var(--radius-card)] border border-border">
      {[0, 1, 2].map((i) => (
        <div key={i} className="flex h-[61px] items-center gap-4 border-t border-rule px-4 first:border-t-0">
          <span className="size-9 rounded-full bg-raised" />
          <span className="h-4 w-40 rounded bg-raised" />
          <span className="ml-auto h-4 w-20 rounded bg-raised" />
        </div>
      ))}
    </div>
  );
}
