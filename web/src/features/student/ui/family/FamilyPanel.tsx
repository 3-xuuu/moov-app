'use client';

import { useTranslations } from 'next-intl';
import { useState, type FormEvent } from 'react';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { BTN_NAVY, CARD, FOCUS, KID_INPUT } from '../hub/styles';
import { AVATARS, avatarEmoji } from './avatars';
import { ChildLoginSection, type LoginForm } from './ChildLoginSection';
import { useAttach, useAttachOtp, useFamilyChildren, useLeaveFamily, useRemoveChild, useSaveChild, type FamilyChild } from './family';

/**
 * Hồ sơ con của gia đình ở chế độ phụ huynh (đã mở khoá bằng PIN): xem, thêm, sửa tên và hình, khoá hồ sơ, và "Máy riêng của con". Tên con chỉ hiện ở đây và trong màn chọn hồ sơ
 * của chính gia đình; giáo viên chỉ thấy biệt danh như trước. Hồ sơ chính (giữ PIN) và hồ sơ đang dùng không khoá được.
 */
export function FamilyPanel({ invite = false, onInviteDone }: { invite?: boolean; onInviteDone?: () => void }) {
  const t = useTranslations('student.family');
  const children = useFamilyChildren(true);
  const save = useSaveChild();
  const remove = useRemoveChild();
  const leave = useLeaveFamily();
  const [editing, setEditing] = useState<FamilyChild | 'new' | null>(null);
  const [name, setName] = useState('');
  const [avatar, setAvatar] = useState<string>(AVATARS[0].id);
  const [loginForms, setLoginForms] = useState<Record<string, LoginForm | undefined>>({});
  const setLoginForm = (id: string, form: LoginForm | undefined) => setLoginForms((forms) => ({ ...forms, [id]: form }));
  // Thẻ mời phụ huynh mới: chỉ khi chưa con nào có tên đăng nhập.
  const invited = invite && children.data?.length && children.data.every((child) => !child.username) ? children.data[0] : undefined;

  function open(target: FamilyChild | 'new') {
    save.reset();
    setEditing(target);
    setName(target === 'new' ? '' : (target.name ?? ''));
    setAvatar(target === 'new' ? AVATARS[0].id : (target.avatar ?? AVATARS[0].id));
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    if (editing == null) return;
    save.mutate({ id: editing === 'new' ? undefined : editing.id, name: name.trim(), avatar }, { onSuccess: () => setEditing(null) });
  }

  return (
    <section aria-labelledby="family-title" className={`flex flex-col gap-3 p-5 ${CARD}`}>
      <div>
        <h2 id="family-title" className="font-display text-lg font-bold">
          {t('title')}
        </h2>
        <p className="mt-1 text-[15px] text-site-text-2">{t('lead')}</p>
      </div>
      {children.isError ? <LoadError error={children.error} onRetry={() => children.refetch()} /> : null}
      {invited ? (
        <div className="rounded-xl border-2 border-site-cyan bg-site-cyan-soft p-4">
          <h3 className="font-display text-base font-semibold text-site-ink">{t('login.invite.title')}</h3>
          <p className="mt-1 text-sm text-site-text-2">{t('login.invite.lead')}</p>
          <div className="mt-3 flex flex-wrap gap-2">
            <button
              type="button"
              onClick={() => {
                setLoginForm(invited.id, 'create');
                onInviteDone?.();
              }}
              className={BTN_NAVY}
            >
              {t('login.create')}
            </button>
            <button type="button" onClick={onInviteDone} className={`min-h-11 px-3 text-sm font-semibold text-site-navy underline ${FOCUS}`}>
              {t('login.invite.skip')}
            </button>
          </div>
        </div>
      ) : null}
      <ul className="flex flex-col gap-2">
        {(children.data ?? []).map((child, index) => (
          <li key={child.id} className="flex flex-col gap-2 rounded-xl border-2 border-site-lift px-3 py-2">
            <div className="flex flex-wrap items-center gap-3">
              <span aria-hidden="true" className="text-3xl leading-none">
                {avatarEmoji(child.avatar)}
              </span>
              <span className="min-w-0 flex-1 font-display text-base font-semibold break-words">
                {child.name ?? t('unnamed', { n: index + 1 })}
                {child.current ? <span className="ml-2 text-sm font-normal text-site-muted">{t('current')}</span> : null}
              </span>
              <button type="button" onClick={() => open(child)} className={`min-h-11 px-2 text-sm font-semibold text-site-navy underline ${FOCUS}`}>
                {t('edit')}
              </button>
              {!child.owner && !child.current ? (
                <button
                  type="button"
                  disabled={remove.isPending}
                  onClick={() => {
                    if (window.confirm(t('removeConfirm', { name: child.name ?? t('unnamed', { n: index + 1 }) }))) remove.mutate(child.id);
                  }}
                  className={`min-h-11 px-2 text-sm font-semibold text-site-red-ink underline disabled:opacity-60 ${FOCUS}`}
                >
                  {t('remove')}
                </button>
              ) : null}
            </div>
            <ChildLoginSection child={child} name={child.name ?? t('unnamed', { n: index + 1 })} form={loginForms[child.id]} onForm={(form) => setLoginForm(child.id, form)} />
          </li>
        ))}
      </ul>
      {remove.isError ? <ErrorNotice error={remove.error} /> : null}

      {editing ? (
        <form onSubmit={submit} className="flex flex-col gap-3 rounded-xl bg-site-paper p-4">
          <label htmlFor="child-name" className="font-display text-[15px] font-semibold text-site-text-2">
            {t('name')}
          </label>
          <input id="child-name" required minLength={2} maxLength={30} value={name} onChange={(e) => setName(e.target.value)} className={KID_INPUT} />
          <fieldset>
            <legend className="mb-2 font-display text-[15px] font-semibold text-site-text-2">{t('avatar')}</legend>
            <div className="flex flex-wrap gap-2">
              {AVATARS.map((option) => (
                <button
                  key={option.id}
                  type="button"
                  aria-pressed={avatar === option.id}
                  aria-label={t(`avatars.${option.id}`)}
                  onClick={() => setAvatar(option.id)}
                  className={`size-12 touch-manipulation rounded-xl border-2 text-2xl ${FOCUS} ${avatar === option.id ? 'border-site-cyan bg-site-cyan-soft' : 'border-site-lift bg-white'}`}
                >
                  {option.emoji}
                </button>
              ))}
            </div>
          </fieldset>
          {save.isError ? <ErrorNotice error={save.error} /> : null}
          <div className="flex gap-2">
            <button type="submit" disabled={save.isPending || name.trim().length < 2} className={`${BTN_NAVY} disabled:opacity-60`}>
              {t('save')}
            </button>
            <button type="button" onClick={() => setEditing(null)} className={`min-h-11 px-3 text-sm font-semibold text-site-navy underline ${FOCUS}`}>
              {t('cancel')}
            </button>
          </div>
        </form>
      ) : (
        <button type="button" onClick={() => open('new')} className={`${BTN_NAVY} self-start`}>
          {t('add')}
        </button>
      )}

      <AttachAccount />

      <div className="border-t-2 border-site-lift pt-3">
        <h3 className="font-display text-base font-semibold">{t('ownDeviceTitle')}</h3>
        <p className="mt-1 text-sm text-site-text-2">{t('ownDeviceLead')}</p>
        {leave.isSuccess ? <p className="mt-2 text-sm font-semibold text-site-green">{t('ownDeviceDone')}</p> : null}
        {leave.isError ? <ErrorNotice error={leave.error} /> : null}
        <button type="button" disabled={leave.isPending || leave.isSuccess} onClick={() => leave.mutate()} className={`mt-2 min-h-11 text-sm font-semibold text-site-navy underline disabled:opacity-60 ${FOCUS}`}>
          {t('ownDeviceButton')}
        </button>
      </div>
    </section>
  );
}

/**
 * Gắn tài khoản học có sẵn của anh chị em (đăng nhập bằng email riêng) vào gia đình này: cần mã OTP của CẢ HAI email, chỉ gắn chứ không gộp tiến độ. Sau khi gắn, email kia cũng đăng nhập
 * vào gia đình này nên chỉ gắn email của người tin tưởng.
 */
function AttachAccount() {
  const t = useTranslations('student.family.attach');
  const sendCodes = useAttachOtp();
  const attach = useAttach();
  const [open, setOpen] = useState(false);
  const [email, setEmail] = useState('');
  const [codeOwn, setCodeOwn] = useState('');
  const [codeOther, setCodeOther] = useState('');

  if (!open) {
    return (
      <button type="button" onClick={() => setOpen(true)} className={`min-h-11 self-start text-sm font-semibold text-site-navy underline ${FOCUS}`}>
        {t('open')}
      </button>
    );
  }
  const sent = sendCodes.isSuccess;
  return (
    <div className="flex flex-col gap-3 rounded-xl bg-site-paper p-4">
      <h3 className="font-display text-base font-semibold">{t('title')}</h3>
      <p className="text-sm text-site-text-2">{t('lead')}</p>
      {attach.isSuccess ? <Notice tone="success">{t('done')}</Notice> : null}
      <label htmlFor="attach-email" className="font-display text-[15px] font-semibold text-site-text-2">
        {t('email')}
      </label>
      <input id="attach-email" type="email" autoComplete="off" maxLength={254} value={email} disabled={sent} onChange={(e) => setEmail(e.target.value)} className={KID_INPUT} />
      {!sent ? (
        <button type="button" disabled={sendCodes.isPending || !email.includes('@')} onClick={() => sendCodes.mutate(email.trim())} className={`${BTN_NAVY} self-start disabled:opacity-60`}>
          {t('send')}
        </button>
      ) : (
        <form
          className="flex flex-col gap-3"
          onSubmit={(event) => {
            event.preventDefault();
            attach.mutate({ email: email.trim(), codeOwn, codeOther });
          }}
        >
          <label htmlFor="attach-own" className="text-sm font-semibold text-site-text-2">
            {t('codeOwn')}
          </label>
          <input id="attach-own" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} required value={codeOwn} onChange={(e) => setCodeOwn(e.target.value.replace(/\D/g, ''))} className={KID_INPUT} />
          <label htmlFor="attach-other" className="text-sm font-semibold text-site-text-2">
            {t('codeOther')}
          </label>
          <input id="attach-other" inputMode="numeric" autoComplete="off" pattern="[0-9]{6}" maxLength={6} required value={codeOther} onChange={(e) => setCodeOther(e.target.value.replace(/\D/g, ''))} className={KID_INPUT} />
          <button type="submit" disabled={attach.isPending || codeOwn.length !== 6 || codeOther.length !== 6 || attach.isSuccess} className={`${BTN_NAVY} self-start disabled:opacity-60`}>
            {t('confirm')}
          </button>
        </form>
      )}
      {sendCodes.isError ? <ErrorNotice error={sendCodes.error} /> : null}
      {attach.isError ? <ErrorNotice error={attach.error} /> : null}
    </div>
  );
}
