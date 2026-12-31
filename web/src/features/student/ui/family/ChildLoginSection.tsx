'use client';

import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState, type FormEvent } from 'react';
import { api, isApiError } from '@/shared/api/http';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { anotherUsername, startLastingRequest, stopSessionReads, suggestUsername, unlessAborted, useRequestAbort, type Credentials } from '../child/childAuth';
import { PasswordField, TEXT_BUTTON, UsernameField } from '../child/fields';
import { useLockedWatcher } from '../hub/parent';
import { BTN_NAVY, BTN_ORANGE, CARD, FOCUS } from '../hub/styles';
import { STUDENT_ME_KEY } from '../useStudentMe';
import { FAMILY_CHILDREN_KEY, type FamilyChild } from './family';

export type LoginForm = 'create' | 'rename' | 'password';

const LINK = `min-h-11 touch-manipulation px-2 text-sm font-semibold underline disabled:opacity-60 ${FOCUS}`;

/** Sau mỗi lần bật, sửa hay tắt (kể cả khi mất câu trả lời: server có thể đã làm): đọc lại danh sách con, và phiên học nếu đó là hồ sơ đang mở. */
function useRefreshLogin(child: FamilyChild) {
  const queryClient = useQueryClient();
  return async () => {
    void queryClient.invalidateQueries({ queryKey: FAMILY_CHILDREN_KEY });
    if (!child.current) return;
    await stopSessionReads(queryClient);
    void queryClient.invalidateQueries({ queryKey: STUDENT_ME_KEY });
  };
}

/**
 * Đăng nhập bằng tên của một con trong khu phụ huynh (Nhóm 19). Đổi hồ sơ đang mở thì api cấp lại cookie phiên, nên request đó sống qua lúc rời màn và chỉ bị bỏ khi đăng xuất
 * hay đổi hồ sơ (`startLastingRequest`). PIN phụ huynh hết hạn giữa chừng thì màn quay về ô nhập PIN, như các việc khác của khu này.
 *
 * @param form form đang mở (giữ ở danh sách con để thẻ mời mở được nó)
 */
export function ChildLoginSection({ child, name, form, onForm }: { child: FamilyChild; name: string; form: LoginForm | undefined; onForm: (form: LoginForm | undefined) => void }) {
  const t = useTranslations('student.family.login');
  const [written, setWritten] = useState<Credentials | null>(null);
  const [done, setDone] = useState<'renamed' | 'disabled' | null>(null);
  const request = useRequestAbort();
  const refresh = useRefreshLogin(child);
  const disable = useMutation({
    mutationFn: () => {
      const signal = child.current ? startLastingRequest() : request.start();
      return unlessAborted(signal, () => api.del<void>(`/api/student/parent/family/children/${child.id}/login`, undefined, signal).then(() => true));
    },
    gcTime: 0,
    networkMode: 'always',
    onSuccess: (ok) => {
      if (ok) setDone('disabled');
    },
    onSettled: refresh,
  });
  const locked = useLockedWatcher(disable.error);

  function open(next: LoginForm) {
    setDone(null);
    disable.reset();
    onForm(next);
  }

  if (written) return <WriteItDown credentials={written} onDone={() => setWritten(null)} />;
  if (form) {
    return (
      <LoginFields
        key={form}
        child={child}
        kind={form}
        onCancel={() => onForm(undefined)}
        onSaved={(sent) => {
          onForm(undefined);
          if (sent.password) setWritten(sent);
          else setDone('renamed');
        }}
      />
    );
  }
  return (
    <div className="flex flex-col gap-1 border-t-2 border-site-lift pt-2">
      {done ? (
        <p role="status" className="text-sm font-semibold text-site-green">
          {t(done)}
        </p>
      ) : null}
      {disable.isError && !locked ? <ErrorNotice error={disable.error} /> : null}
      {child.username ? (
        <>
          <p className="text-[15px] break-all text-site-text-2">{t.rich('current', { username: child.username, b: (chunks) => <b className="num font-display text-site-ink">{chunks}</b> })}</p>
          <div className="-mx-2 flex flex-wrap gap-x-2">
            <button type="button" disabled={disable.isPending} onClick={() => open('rename')} className={`${LINK} text-site-navy`}>
              {t('rename')}
            </button>
            <button type="button" disabled={disable.isPending} onClick={() => open('password')} className={`${LINK} text-site-navy`}>
              {t('resetPassword')}
            </button>
            <button
              type="button"
              disabled={disable.isPending}
              aria-busy={disable.isPending || undefined}
              onClick={() => {
                setDone(null);
                if (window.confirm(t('disableConfirm', { name }))) disable.mutate();
              }}
              className={`${LINK} text-site-red-ink`}
            >
              {t('disable')}
            </button>
          </div>
        </>
      ) : (
        <button type="button" onClick={() => open('create')} className={`${LINK} -mx-2 self-start text-site-navy`}>
          {t('create')}
        </button>
      )}
    </div>
  );
}

/**
 * Một trong ba việc: tạo (tên gợi ý và 6 số), đổi tên (mật khẩu trống), đặt lại mật khẩu. PUT gọi lặp được nên mất câu trả lời thì bấm lại là ra đúng kết quả. Mật khẩu đọc từ
 * state, `gcTime: 0`: không nằm lại trong cache.
 */
function LoginFields({ child, kind, onCancel, onSaved }: { child: FamilyChild; kind: LoginForm; onCancel: () => void; onSaved: (sent: Credentials) => void }) {
  const t = useTranslations('student.family.login');
  const tFamily = useTranslations('student.family');
  const tChild = useTranslations('student.child');
  const [username, setUsername] = useState(() => (kind === 'create' ? suggestUsername() : (child.username ?? '')));
  const [password, setPassword] = useState('');
  const [other, setOther] = useState<string | null>(null);
  const request = useRequestAbort();
  const refresh = useRefreshLogin(child);
  const save = useMutation({
    mutationFn: () => {
      const signal = child.current ? startLastingRequest() : request.start();
      // Chụp lúc gửi: màn chép lại phải hiện đúng thứ server nhận.
      const sent: Credentials = { username: (kind === 'password' ? (child.username ?? '') : username).trim().toLowerCase(), password: kind === 'rename' ? '' : password };
      return unlessAborted(signal, () => api.put<void>(`/api/student/parent/family/children/${child.id}/login`, sent, signal).then(() => sent));
    },
    gcTime: 0,
    networkMode: 'always',
    onSuccess: (sent) => {
      if (sent) onSaved(sent);
    },
    onError: (error) => setOther(isApiError(error, 'USERNAME_TAKEN') ? anotherUsername(username) : null),
    onSettled: refresh,
  });
  const locked = useLockedWatcher(save.error);

  const changeName = (value: string) => {
    setUsername(value);
    setOther(null);
    if (save.isError) save.reset();
  };
  const complete = (kind === 'password' || !!username.trim()) && (kind === 'rename' || password.length === 6);

  function submit(event: FormEvent) {
    event.preventDefault();
    save.mutate();
  }

  return (
    <form onSubmit={submit} className="rounded-xl bg-site-paper p-3">
      <fieldset disabled={save.isPending} className="flex min-w-0 flex-col gap-3">
        <h3 className="font-display text-base font-semibold">{t(kind === 'create' ? 'create' : kind === 'rename' ? 'rename' : 'resetPassword')}</h3>
        {kind === 'create' ? <p className="text-sm text-site-text-2">{t('createLead')}</p> : null}
        {kind === 'password' ? (
          <div className="flex flex-col gap-1 text-sm text-site-text-2">
            <p className="break-all">{t.rich('current', { username: child.username ?? '', b: (chunks) => <b className="num font-display text-site-ink">{chunks}</b> })}</p>
            <p>{t('signedOut')}</p>
          </div>
        ) : (
          <div>
            <UsernameField
              value={username}
              onChange={changeName}
              autoComplete="off"
              invalid={isApiError(save.error, 'USERNAME_TAKEN') || isApiError(save.error, 'USERNAME_INVALID')}
              hint={tChild('signup.usernameHint')}
            />
            <button type="button" onClick={() => changeName(suggestUsername())} className={`${TEXT_BUTTON} text-[15px]`}>
              {tChild('signup.anotherName')}
            </button>
          </div>
        )}
        {kind === 'rename' ? null : (
          <PasswordField
            label={tChild('password')}
            hint={tChild('forgot.passwordHint')}
            value={password}
            onChange={(value) => {
              setPassword(value);
              if (save.isError) save.reset();
            }}
            autoComplete="new-password"
            invalid={isApiError(save.error, 'PASSWORD_WEAK')}
          />
        )}
        {save.isError && !locked ? (
          <ErrorNotice error={save.error}>
            {other ? (
              <button type="button" onClick={() => changeName(other)} className={`${BTN_NAVY} mt-2 w-full`}>
                {tChild('signup.useName', { name: other })}
              </button>
            ) : null}
          </ErrorNotice>
        ) : null}
        <button type="submit" disabled={!complete || save.isPending} aria-busy={save.isPending} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
          {t(kind === 'create' ? 'create' : kind === 'rename' ? 'saveName' : 'savePassword')}
        </button>
        <button type="button" onClick={onCancel} className={`${TEXT_BUTTON} mx-auto text-sm`}>
          {tFamily('cancel')}
        </button>
      </fieldset>
    </form>
  );
}

/** Tên và 6 số vừa đặt, hiện một lần cho phụ huynh chép cho con. Chỉ nằm trong bộ nhớ của màn. */
function WriteItDown({ credentials, onDone }: { credentials: Credentials; onDone: () => void }) {
  const t = useTranslations('student.family.login');
  const tChild = useTranslations('student.child');
  const rows = [
    { label: tChild('username'), value: credentials.username },
    { label: tChild('password'), value: credentials.password },
  ];
  return (
    <div className="flex flex-col gap-3 rounded-xl bg-site-paper p-3">
      <p role="status" className="text-[15px] text-site-text-2">
        {t('writeDown')}
      </p>
      <dl className="flex flex-col gap-2">
        {rows.map((row) => (
          <div key={row.label} className={`p-3 text-center ${CARD}`}>
            <dt className="text-sm font-semibold text-site-text-2">{row.label}</dt>
            <dd className="num font-display text-2xl font-bold tracking-[0.06em] break-all text-site-navy">{row.value}</dd>
          </div>
        ))}
      </dl>
      <button type="button" onClick={onDone} className={`${BTN_NAVY} w-full`}>
        {t('written')}
      </button>
    </div>
  );
}
