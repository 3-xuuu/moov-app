'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useId, useRef } from 'react';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { useResetLogin } from './queries';

/** Hỏi lại rồi đặt lại mật khẩu; đặt xong thì hiện tên và mật khẩu tạm MỘT lần, đóng hộp là mất (Nhóm 19). */
export function ResetLoginDialog({ studentId, name, onClose }: { studentId: string; name: string; onClose: () => void }) {
  const t = useTranslations('centerAdmin.students.login');
  const reset = useResetLogin(studentId);
  if (reset.data) return <TempPassword username={reset.data.username ?? ''} password={reset.data.password ?? ''} onClose={onClose} />;
  return (
    <ConfirmDialog
      title={t('title')}
      confirmLabel={t('confirm')}
      confirmVariant="primary"
      cancelLabel={t('cancel')}
      pending={reset.isPending}
      error={reset.error}
      onConfirm={() => reset.mutate()}
      onCancel={onClose}
    >
      <p className="break-words">{t('text', { name })}</p>
    </ConfirmDialog>
  );
}

/** Không đóng khi bấm ra ngoài: lỡ tay là mất số, phải đặt lại lần nữa (mỗi ngày chỉ được vài lần). */
function TempPassword({ username, password, onClose }: { username: string; password: string; onClose: () => void }) {
  const t = useTranslations('centerAdmin.students.login');
  const titleId = useId();
  const ref = useRef<HTMLDialogElement>(null);
  const title = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    const dialog = ref.current;
    if (dialog && !dialog.open) dialog.showModal();
    // Focus vào tiêu đề chứ không vào nút: bấm Enter hai lần ở hộp hỏi lại không được đóng luôn hộp này.
    title.current?.focus();
    return () => dialog?.close();
  }, []);

  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
      className="m-auto w-[min(92vw,480px)] rounded-[var(--radius-card)] border border-border bg-surface p-0 text-ink shadow-xl backdrop:bg-[rgba(11,22,52,0.5)]"
    >
      <div className="flex flex-col gap-3 px-6 py-5">
        <h2 id={titleId} ref={title} tabIndex={-1} className="text-xl leading-7 font-bold outline-none">
          {t('doneTitle')}
        </h2>
        <dl role="status" className="grid gap-3">
          {[
            { label: t('username'), value: username },
            { label: t('password'), value: password },
          ].map((row) => (
            <div key={row.label} className="rounded-[10px] border border-border px-3 py-2">
              <dt className="text-[13px] text-muted">{row.label}</dt>
              <dd className="num font-mono text-2xl font-bold tracking-wide break-all">{row.value}</dd>
            </div>
          ))}
        </dl>
        <p className="text-[15px]">{t('mustChange')}</p>
      </div>
      <div className="flex justify-end border-t border-rule px-6 py-4">
        <Button variant="primary" className="min-h-11" onClick={onClose}>
          {t('close')}
        </Button>
      </div>
    </dialog>
  );
}
