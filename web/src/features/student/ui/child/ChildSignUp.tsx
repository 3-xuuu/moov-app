'use client';

import { useMutation } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import { useRef, useState, type FormEvent } from 'react';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { CODE_LENGTH, cleanCode } from '@/shared/passCode';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { useConsentLinks } from '@/shared/ui/LegalLinks';
import { codeErrorOf, CodeErrorBox, formatCode, ReadyCode } from '../activationCode';
import { NightShell } from '../auth/NightShell';
import { SegmentedCode } from '../auth/SegmentedCode';
import { BTN_NAVY, BTN_ORANGE, CARD } from '../hub/styles';
import { anotherUsername, isAnswerLost, signInAfterLostAnswer, suggestUsername, unlessAborted, useRequestAbort, withAttempt, type Credentials } from './childAuth';
import { PasswordField, TEXT_BUTTON, UsernameField } from './fields';

export type Registered = components['schemas']['ChildRegistered'];

/** Một lần gửi mà không biết server đã ghi hay chưa. */
type Attempt = Credentials & { code: string };

/**
 * "Em chưa có tài khoản" ở `/activate` (Nhóm 19): bé không có email tự tạo tài khoản bằng mã thẻ. Một form: mã (nếu link chưa có), tên gợi ý, 6 số, đồng ý Điều khoản.
 * Api tạo tài khoản và kích hoạt mã trong một transaction, nên lỗi 4xx nào cũng chưa dùng mã; những gì em đã nhập vẫn còn để sửa rồi bấm lại. Riêng mất câu trả lời thì xem
 * {@link signInAfterLostAnswer} (mã đã được dùng có thể là bởi chính lần gửi đó).
 *
 * @param onCreated nhận kết quả và mật khẩu đã gửi, để hiện một lần cho em chép lại (chỉ giữ trong bộ nhớ). Kết quả không có `activated` là vào lại được sau khi mất câu trả lời
 */
export function ChildSignUp({
  center,
  initialCode,
  onBack,
  onCreated,
}: {
  center: { name: string; logoUrl: string | null };
  initialCode: string;
  onBack: () => void;
  onCreated: (result: Registered, password: string) => void;
}) {
  const t = useTranslations('student.child.signup');
  const tActivate = useTranslations('student.activate');
  const tChild = useTranslations('student.child');
  const locale = useLocale();
  const consent = useConsentLinks();
  const linkCode = cleanCode(initialCode);
  const [code, setCode] = useState(() => formatCode(initialCode));
  const [username, setUsername] = useState(suggestUsername);
  const [password, setPassword] = useState('');
  const [agreed, setAgreed] = useState(false);
  const [other, setOther] = useState<string | null>(null);
  const lost = useRef<Attempt[]>([]);
  const request = useRequestAbort();

  const register = useMutation({
    mutationFn: () => {
      const signal = request.start();
      // Chụp lúc gửi: màn chép lại phải hiện đúng thứ server nhận, không phải thứ đang nằm trong ô lúc câu trả lời về.
      const sent: Attempt = { code: cleanCode(code), username: username.trim(), password };
      return unlessAborted(signal, async (): Promise<{ result: Registered; password: string }> => {
        try {
          const result = await api.post<Registered>('/api/student/auth/register', { code, username: sent.username, password: sent.password, acceptTerms: agreed, locale }, signal);
          return { result, password: sent.password };
        } catch (error) {
          if (isAnswerLost(error)) {
            lost.current = withAttempt(lost.current, sent);
          } else if (isApiError(error, 'CODE_ALREADY_USED')) {
            const mine = await signInAfterLostAnswer(lost.current.filter((attempt) => attempt.code === sent.code), signal);
            if (mine) return { result: { session: mine.session }, password: mine.password };
          }
          throw error;
        }
      });
    },
    gcTime: 0,
    networkMode: 'always',
    onSuccess: (done) => {
      if (done) onCreated(done.result, done.password);
    },
    // Tên có người dùng: gợi ý ngay tên khác, giữ nguyên mọi thứ em đã nhập.
    onError: (error) => setOther(isApiError(error, 'USERNAME_TAKEN') ? anotherUsername(username) : null),
  });

  const codeError = codeErrorOf(register.error);
  // Link đã có đủ mã thì không bắt em gõ lại; api chê mã đó thì mở ô ra để em đối chiếu với thẻ và sửa. Đã mở thì để nguyên (gõ tiếp không làm ô biến mất).
  const [editCode, setEditCode] = useState(linkCode.length !== CODE_LENGTH);
  if (codeError && !editCode) setEditCode(true);

  function submit(event: FormEvent) {
    event.preventDefault();
    register.mutate();
  }
  const changeName = (name: string) => {
    setUsername(name);
    setOther(null);
    if (register.isError) register.reset();
  };
  const nameError = isApiError(register.error, 'USERNAME_TAKEN') || isApiError(register.error, 'USERNAME_INVALID');

  return (
    <NightShell
      center={center}
      art={codeError ? { src: '/site/mascot-sad.webp', width: 320, height: 420, className: 'h-[170px] w-auto' } : undefined}
      bubble={codeError ? tActivate(`bubble.${codeError}`) : t('bubble')}
    >
      <form onSubmit={submit}>
        <fieldset disabled={register.isPending} className="flex min-w-0 flex-col gap-4">
          <h1 className="text-center font-display text-[28px] leading-tight font-bold">{t('title')}</h1>
          {editCode ? (
            <SegmentedCode
              label={tActivate('code')}
              hint={tActivate('codeHint')}
              groups={[4, 4, 4, 4]}
              display={cleanCode(code)}
              tone={codeError ? 'error' : 'normal'}
              name="code"
              value={code}
              onChange={(e) => {
                setCode(formatCode(e.target.value));
                if (register.isError) register.reset();
              }}
              autoComplete="off"
              autoCapitalize="characters"
              autoCorrect="off"
              spellCheck={false}
              required
              minLength={CODE_LENGTH + 3}
              aria-invalid={codeError ? true : undefined}
            />
          ) : (
            <ReadyCode code={linkCode} />
          )}
          <div>
            <UsernameField value={username} onChange={changeName} invalid={nameError} hint={t('usernameHint')} />
            <button type="button" onClick={() => changeName(suggestUsername())} className={`${TEXT_BUTTON} text-[15px]`}>
              {t('anotherName')}
            </button>
          </div>
          <PasswordField
            label={tChild('password')}
            hint={tChild('forgot.passwordHint')}
            value={password}
            onChange={(value) => {
              setPassword(value);
              if (register.isError) register.reset();
            }}
            autoComplete="new-password"
            invalid={isApiError(register.error, 'PASSWORD_WEAK')}
          />
          {/* Vùng bấm cả dòng, tối thiểu 44px (AGENTS.md, mục Giao diện). */}
          <label className="flex min-h-11 items-start gap-3 text-[15px] text-site-text">
            <input type="checkbox" required checked={agreed} onChange={(e) => setAgreed(e.target.checked)} className="mt-0.5 size-6 shrink-0 accent-site-green" />
            <span>{consent.hasCenterPolicy ? tActivate.rich('terms', { center: center.name, ...consent.tags }) : tActivate.rich('termsMoov', consent.tags)}</span>
          </label>
          {/* Lỗi nằm ngay trên nút vừa bấm: form dài, báo ở đầu màn thì bé không thấy. */}
          {codeError ? (
            <CodeErrorBox name={codeError} error={register.error} />
          ) : register.isError ? (
            <ErrorNotice error={register.error}>
              {other ? (
                <button type="button" onClick={() => changeName(other)} className={`${BTN_NAVY} mt-2 w-full`}>
                  {t('useName', { name: other })}
                </button>
              ) : null}
            </ErrorNotice>
          ) : null}
          <button type="submit" disabled={!username.trim() || password.length !== 6 || !agreed || register.isPending} aria-busy={register.isPending} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
            {t('submit')}
          </button>
          <button type="button" onClick={onBack} className={`${TEXT_BUTTON} mx-auto`}>
            {t('haveAccount')}
          </button>
        </fieldset>
      </form>
    </NightShell>
  );
}

/** Tên và mật khẩu hiện MỘT lần cho em chép lại (tài khoản không có email bố mẹ: mất là phải nhờ thầy cô). */
export function WriteItDown({ center, username, password, onDone }: { center: { name: string; logoUrl: string | null }; username: string; password: string; onDone: () => void }) {
  const t = useTranslations('student.child.created');
  const tChild = useTranslations('student.child');
  const rows = [
    { label: tChild('username'), value: username },
    { label: tChild('password'), value: password },
  ];
  return (
    <NightShell center={center} bubble={t('bubble')}>
      <div className="flex flex-col gap-4">
        <h1 className="text-center font-display text-[28px] leading-tight font-bold">{t('title')}</h1>
        <p role="status" className="text-center text-base text-site-text-2">
          {t('lead')}
        </p>
        <dl className="flex flex-col gap-3">
          {rows.map((row) => (
            <div key={row.label} className={`p-4 text-center ${CARD}`}>
              <dt className="font-display text-[15px] font-semibold text-site-text-2">{row.label}</dt>
              <dd className="num mt-1 font-display text-[28px] font-bold tracking-[0.08em] break-all text-site-navy">{row.value}</dd>
            </div>
          ))}
        </dl>
        <button type="button" onClick={onDone} className={`${BTN_ORANGE} w-full`}>
          {t('done')}
        </button>
      </div>
    </NightShell>
  );
}
