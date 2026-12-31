'use client';

import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useRouter } from 'next/navigation';
import { useRef, useState, type FormEvent, type ReactNode } from 'react';
import { api, isApiError } from '@/shared/api/http';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { safeNext } from '@/shared/urls';
import { NightShell } from '../auth/NightShell';
import { BTN_ORANGE } from '../hub/styles';
import { STUDENT_ME_KEY, useStudentMe, type StudentSession } from '../useStudentMe';
import { useSignOut } from '../useSignOut';
import { enterSession, forgetTempPassword, isAnswerLost, stopSessionReads, tempPasswordOf, unlessAborted, useRequestAbort, withAttempt } from './childAuth';
import { PasswordField, TEXT_BUTTON } from './fields';

/**
 * Chặn MỌI màn học sinh khi api báo `mustChangePassword` (thầy cô vừa đặt mật khẩu tạm; Nhóm 19). Đặt ở layout học sinh nên che cả `(hub)`, `(focus)` và đường dẫn mở thẳng:
 * các trang con không được dựng. Api chỉ báo cờ, việc bắt đổi do web làm.
 */
export function PasswordGate({ center, children }: { center: { name: string; logoUrl: string | null }; children: ReactNode }) {
  const me = useStudentMe();
  const student = me.data?.student;
  if (!student?.mustChangePassword) return children;
  return <NewPassword key={student.id} center={center} studentId={student.id ?? ''} username={student.username ?? ''} />;
}

function NewPassword({ center, studentId, username }: { center: { name: string; logoUrl: string | null }; studentId: string; username: string }) {
  const t = useTranslations('student.child.change');
  const tMe = useTranslations('student.me');
  const queryClient = useQueryClient();
  const router = useRouter();
  // Vừa đăng nhập ở trang này thì đã có mật khẩu tạm trong bộ nhớ; tải lại trang thì hỏi em.
  const [remembered, setRemembered] = useState(() => tempPasswordOf(studentId));
  const [current, setCurrent] = useState('');
  const [password, setPassword] = useState('');
  const signOut = useSignOut(
    (count) => tMe('signOutPending', { count }),
    () => router.push('/'),
  );

  /** Hết phải đổi: quên mật khẩu tạm. "Đăng nhập lại" dẫn về trang chủ kèm `next` là trang đang học dở: đi tiếp tới đó. */
  function leave() {
    forgetTempPassword();
    const next = safeNext(new URLSearchParams(window.location.search).get('next'), window.location.origin);
    if (next) window.location.assign(next);
  }

  const request = useRequestAbort();
  /** Các số mới đã gửi mà mất câu trả lời: server có thể đang giữ một trong số đó. Chỉ trong bộ nhớ. */
  const lost = useRef<string[]>([]);

  async function changeFrom(currentPassword: string, signal: AbortSignal) {
    try {
      await api.post<void>('/api/student/password', { currentPassword, password }, signal);
    } catch (error) {
      if (isAnswerLost(error)) lost.current = withAttempt(lost.current, password);
      throw error;
    }
  }

  /** @returns false nếu phiên đang có không còn là của em này (đã chuyển sang màn của phiên đó) */
  async function save(signal: AbortSignal): Promise<boolean> {
    try {
      await changeFrom(remembered ?? current, signal);
    } catch (error) {
      if (!isApiError(error, 'LOGIN_INVALID') && !isApiError(error, 'UNAUTHENTICATED')) throw error;
      // Có thể mật khẩu đã đổi xong ở tab khác, hay lần trước đổi được mà mất câu trả lời (hoặc phiên đã bị thu hồi): hỏi lại, đừng bắt em thử mãi và tốn lượt sai.
      // Hỏi không được (mất mạng) thì ném đúng lỗi đó.
      const session = await api.get<StudentSession>('/api/student/auth/me', undefined, signal).catch((failure: unknown) => {
        if (isApiError(failure, 'UNAUTHENTICATED')) return null;
        throw failure;
      });
      // Phiên đã hết, hoặc tab khác đã đăng nhập bé khác: không đổi mật khẩu của ai, không mở app dưới tên em này.
      if (!session || session.student?.id !== studentId) {
        forgetTempPassword();
        await enterSession(queryClient, session);
        return false;
      }
      if (session.student?.mustChangePassword) throw error;
      // Hết phải đổi, mà có thể nhờ một lần gửi trước với số KHÁC: đổi tiếp sang số em vừa gõ. LOGIN_INVALID ở mọi số đã nhớ là đã đổi ở nơi khác: cho qua.
      for (const earlier of lost.current.filter((value) => value !== password)) {
        try {
          await changeFrom(earlier, signal);
          break;
        } catch (failure) {
          if (!isApiError(failure, 'LOGIN_INVALID')) throw failure;
        }
      }
    }
    return true;
  }

  // Câu trả lời đổi mật khẩu cấp cookie phiên MỚI: về sau khi đã đăng xuất thì máy lại vào tài khoản em đó. Nên bỏ request (đăng xuất, rời màn) và không ghi gì sau đó.
  const change = useMutation({
    mutationFn: async () => {
      const signal = request.start();
      return { signal, saved: await unlessAborted(signal, () => save(signal)) };
    },
    gcTime: 0,
    networkMode: 'always',
    onSuccess: async ({ signal, saved }) => {
      if (!saved) return;
      await stopSessionReads(queryClient);
      if (signal.aborted) return;
      queryClient.setQueryData<StudentSession | null>(STUDENT_ME_KEY, (session) => (session?.student ? { ...session, student: { ...session.student, mustChangePassword: false } } : session));
      leave();
    },
    onError: (error) => {
      // Vẫn phải đổi mà mật khẩu nhớ sẵn không còn đúng (thầy cô vừa đặt lại lần nữa): hỏi em.
      if (!isApiError(error, 'LOGIN_INVALID')) return;
      forgetTempPassword();
      setRemembered(null);
      setCurrent('');
    },
  });

  function submit(event: FormEvent) {
    event.preventDefault();
    change.mutate();
  }
  const wrong = isApiError(change.error, 'LOGIN_INVALID');

  return (
    <NightShell center={center} bubble={t('bubble')}>
      <form onSubmit={submit} className="flex flex-col gap-4">
        <fieldset disabled={change.isPending || signOut.isPending} className="flex min-w-0 flex-col gap-4">
          <div className="text-center">
            <h1 className="font-display text-[28px] leading-tight font-bold">{t('title')}</h1>
            <p className="mt-1 text-base text-site-text-2">{t('lead', { username })}</p>
          </div>
          {change.isError ? <ErrorNotice error={change.error} message={wrong ? t('wrongCurrent') : undefined} /> : null}
          {remembered === null ? <PasswordField label={t('current')} value={current} onChange={setCurrent} autoComplete="current-password" invalid={wrong} /> : null}
          <PasswordField
            label={t('new')}
            hint={t('hint')}
            value={password}
            onChange={setPassword}
            autoComplete="new-password"
            invalid={isApiError(change.error, 'PASSWORD_WEAK') || isApiError(change.error, 'PASSWORD_UNCHANGED')}
          />
          <button type="submit" disabled={(remembered === null && current.length !== 6) || password.length !== 6 || change.isPending} aria-busy={change.isPending} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
            {t('submit')}
          </button>
        </fieldset>
        {/* Ngoài fieldset: đang chờ mà mạng treo thì em vẫn đăng xuất được. */}
        <button
          type="button"
          disabled={signOut.isPending}
          onClick={() => {
            // Bỏ lần đổi mật khẩu đang bay TRƯỚC khi gọi logout.
            request.abort();
            signOut.mutate();
          }}
          className={`${TEXT_BUTTON} mx-auto`}
        >
          {tMe('signOut')}
        </button>
        {signOut.isError ? <ErrorNotice error={signOut.error} /> : null}
      </form>
    </NightShell>
  );
}
