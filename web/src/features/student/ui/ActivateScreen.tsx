'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import { CODE_LENGTH, cleanCode, groupCode } from '@/shared/passCode';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { StudentLogin } from './StudentLogin';
import { STUDENT_ME_KEY, useStudentMe } from './useStudentMe';

type Activated = components['schemas']['Activated'];
type ActivationContext = components['schemas']['Context'];

/** Chữ hoa, bỏ gạch và khoảng trắng, tối đa 16 ký tự; hiện lại dạng XXXX-XXXX-XXXX-XXXX cho dễ đối chiếu với thẻ. */
const formatCode = (raw: string): string => groupCode(cleanCode(raw));

/**
 * Trang đích của link trong QR trên thẻ (`/activate?code=...`): mã đã điền sẵn. Học sinh chưa đăng nhập thì đăng nhập
 * trước ngay tại đây rồi vào thẳng bước kích hoạt, không bị đưa đi trang khác.
 */
export function ActivateScreen({ initialCode, centerName }: { initialCode: string; centerName: string }) {
  const t = useTranslations('student.activate');
  const me = useStudentMe();
  const queryClient = useQueryClient();

  if (me.isPending) return <LoadingLine />;
  if (me.isError) return <RetryNotice onRetry={() => me.refetch()} error={me.error} />;
  if (!me.data) {
    return (
      <div className="flex flex-col gap-5">
        <Intro title={t('title')} text={t('intro')} />
        <StudentLogin onLoggedIn={(session) => queryClient.setQueryData(STUDENT_ME_KEY, session)} />
      </div>
    );
  }
  return <ActivateForm initialCode={initialCode} centerName={centerName} contact={me.data.student?.contact ?? ''} />;
}

function ActivateForm({ initialCode, centerName, contact }: { initialCode: string; centerName: string; contact: string }) {
  const t = useTranslations('student.activate');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [code, setCode] = useState(() => formatCode(initialCode));
  const [agreed, setAgreed] = useState(false);
  const [done, setDone] = useState<Activated | null>(null);

  const context = useQuery({ queryKey: ['student', 'activation'], queryFn: () => api.get<ActivationContext>('/api/student/activation') });
  const needsTerms = context.data ? !context.data.termsAccepted : false;

  const activate = useMutation({
    mutationFn: () => api.post<Activated>('/api/student/activate', { code, acceptTerms: context.data ? agreed || !needsTerms : false }),
    onSuccess: (result) => {
      setDone(result);
      void queryClient.invalidateQueries({ queryKey: ['student', 'activation'] });
      void queryClient.invalidateQueries({ queryKey: ['student', 'enrollments'] });
      void queryClient.invalidateQueries({ queryKey: ['student', 'home'] });
      void queryClient.invalidateQueries({ queryKey: ['student', 'centers'] });
    },
  });

  const signOut = useMutation({
    mutationFn: () => api.post<void>('/api/student/auth/logout'),
    onSuccess: () => {
      // Như MeScreen: xoá mọi cache của học sinh (trang chủ, tiến độ, trung tâm...), máy dùng chung trong nhà thì em sau
      // đăng nhập không thấy dữ liệu của em trước. Key của các query này không chứa id học sinh.
      queryClient.removeQueries({ queryKey: ['student'] });
      queryClient.setQueryData(STUDENT_ME_KEY, null);
    },
  });

  function submit(event: FormEvent) {
    event.preventDefault();
    activate.mutate();
  }

  if (done) {
    const until = done.accessEnd ? format.dateTime(new Date(done.accessEnd), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '';
    return (
      <div className="flex flex-col gap-4">
        <Notice tone="success">
          <p className="font-semibold">{t('doneTitle')}</p>
          <p className="mt-1">{t(done.renewed ? 'doneRenewed' : 'done', { course: done.courseTitle ?? '', center: done.centerName ?? centerName })}</p>
          <p className="num mt-1">{t('until', { date: until })}</p>
        </Notice>
        <div className="flex flex-wrap gap-2">
          <Link href="/" className="inline-flex h-11 items-center rounded-[var(--radius-control)] bg-primary px-4 text-sm font-medium text-white">
            {t('toHome')}
          </Link>
          <Button className="h-11" onClick={() => { setDone(null); setCode(''); activate.reset(); }}>
            {t('another')}
          </Button>
        </div>
      </div>
    );
  }

  return (
    <form onSubmit={submit} className="flex flex-col gap-4">
      <Intro title={t('title')} text={t('intro')} />
      <p className="flex flex-wrap items-center justify-between gap-2 text-sm text-muted">
        <span>{t('signedInAs', { contact })}</span>
        <Button variant="ghost" className="h-9 px-2" pending={signOut.isPending} onClick={() => signOut.mutate()}>
          {t('signOut')}
        </Button>
      </p>
      {activate.isError ? <Notice tone="error">{errorText(activate.error)}</Notice> : null}
      {context.isError ? <Notice tone="error">{errorText(context.error)}</Notice> : null}
      <TextField
        label={t('code')}
        name="code"
        value={code}
        onChange={(e) => setCode(formatCode(e.target.value))}
        autoComplete="off"
        autoCapitalize="characters"
        autoCorrect="off"
        spellCheck={false}
        required
        minLength={CODE_LENGTH + 3}
        hint={t('codeHint')}
        className="[&_input]:font-mono [&_input]:tracking-wider"
      />
      {needsTerms ? (
        // Vùng bấm cả dòng, tối thiểu 44px (AGENTS.md, mục Giao diện).
        <label className="flex min-h-11 items-start gap-3 text-sm">
          <input type="checkbox" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} className="mt-0.5 size-5 shrink-0 accent-accent" />
          <span>{t('terms', { center: centerName, version: context.data?.termsVersion ?? '' })}</span>
        </label>
      ) : null}
      <Button type="submit" variant="primary" className="h-11" pending={activate.isPending} disabled={!context.data || (needsTerms && !agreed)}>
        {t('submit')}
      </Button>
    </form>
  );
}

function Intro({ title, text }: { title: string; text: string }) {
  return (
    <div>
      <h1 className="text-2xl font-semibold tracking-[-0.01em]">{title}</h1>
      <p className="mt-1 text-sm text-muted">{text}</p>
    </div>
  );
}

function LoadingLine() {
  const t = useTranslations('common');
  return <p className="text-sm text-muted">{t('loading')}</p>;
}

function RetryNotice({ error, onRetry }: { error: unknown; onRetry: () => void }) {
  const t = useTranslations('common');
  const errorText = useErrorMessage();
  return (
    <div className="flex flex-col items-start gap-3">
      <Notice tone="error">{errorText(error)}</Notice>
      <Button onClick={onRetry}>{t('retry')}</Button>
    </div>
  );
}
