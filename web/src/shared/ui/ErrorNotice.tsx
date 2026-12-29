'use client';

import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { useTranslations } from 'next-intl';
import { use, type ReactNode } from 'react';
import { AdminContext } from '@/features/center-admin/ui/AdminContext';
import { ApiError } from '@/shared/api/http';
import { Button, BUTTON_BASE, CREDIT_BUTTON, SECONDARY_BUTTON } from './Button';
import { ERROR_ACTION_PATHS, errorAction, isStaffPath, signInUrl, type ErrorActionKind } from './errorActions';
import { Notice } from './Notice';
import { useErrorMessage } from './useErrorMessage';

type BodyProps = {
  error: unknown;
  /** Câu riêng của màn cho lỗi này (ví dụ file quá lớn); bỏ trống thì câu theo mã. */
  message?: ReactNode;
  /** Phần đứng sau câu báo (ví dụ "bấm Lưu lại để lưu phần còn lại"). */
  children?: ReactNode;
};

/** Nút đi xử lý theo khu và vai trò đang đứng (`AdminContext` chỉ có trong khu quản trị trung tâm). */
export function useErrorAction(error: unknown, canRetry: boolean): ErrorActionKind | null {
  const session = use(AdminContext);
  return errorAction(error, session ? { role: session.role, isMoov: session.isMoov } : null, canRetry);
}

/** Câu theo mã, câu "nhờ chủ trung tâm" khi giáo viên gặp lỗi về ví, và mã hỗ trợ của lỗi hệ thống. */
export function ErrorBody({ error, message, children, action }: BodyProps & { action: ErrorActionKind | null }) {
  const t = useTranslations('errorNotice');
  const errorText = useErrorMessage();
  const ref = error instanceof ApiError ? error.ref : undefined;
  return (
    <>
      {message ?? errorText(error)}
      {children ? <> {children}</> : null}
      {action === 'askOwnerTopup' ? <span className="mt-1 block">{t('askOwnerTopup')}</span> : null}
      {ref ? <span className="mt-1 block text-xs">{t('ref', { ref })}</span> : null}
    </>
  );
}

/**
 * Nút của một `ErrorActionKind`; loại không có nút thì không hiện gì. Cao 44px cho ngón tay.
 * @param keepPage lỗi của việc đang làm dở (lưu form): ở khu của nhân sự thì mở tab mới, để những gì đã gõ còn nguyên mà bấm lại. App học sinh
 *                 luôn đi trong cùng tab: app cài lên iPhone mở tab mới là mở sang Safari, nơi có phiên khác.
 */
export function ErrorActionButton({ action, onRetry, keepPage = false }: { action: ErrorActionKind | null; onRetry?: () => void; keepPage?: boolean }) {
  const newTab = isStaffPath(usePathname()) && keepPage;
  const t = useTranslations('errorNotice');
  const tCommon = useTranslations('common');
  if (action === 'retry' && onRetry) {
    return (
      <Button className="min-h-11" onClick={onRetry}>
        {tCommon('retry')}
      </Button>
    );
  }
  if (action === 'signIn') {
    // Tải lại cả trang (như `useLoginRedirect`): bỏ hết cache của phiên đã hết.
    return (
      <NewTabHint show={newTab}>
        <Button
          className="min-h-11"
          onClick={() => {
            const url = signInUrl(window.location.href);
            if (newTab) window.open(url, '_blank', 'noopener');
            else window.location.assign(url);
          }}
        >
          {t('signIn')}
        </Button>
      </NewTabHint>
    );
  }
  if (action === 'topup' || action === 'quota') {
    return (
      <NewTabHint show={newTab}>
        <Link href={ERROR_ACTION_PATHS[action]} target={newTab ? '_blank' : undefined} className={`${BUTTON_BASE} min-h-11 ${action === 'topup' ? CREDIT_BUTTON : SECONDARY_BUTTON}`}>
          {t(action)}
        </Link>
      </NewTabHint>
    );
  }
  return null;
}

function NewTabHint({ show, children }: { show: boolean; children: ReactNode }) {
  const t = useTranslations('errorNotice');
  if (!show) return children;
  return (
    <span className="flex flex-col items-start gap-1">
      {children}
      <span className="text-xs">{t('newTab')}</span>
    </span>
  );
}

/**
 * Lỗi của api ngay cạnh chỗ bấm: câu theo mã, nút đi xử lý (nếu người này làm được), mã hỗ trợ nếu là lỗi hệ thống. Câu kiểm tra form tại chỗ
 * thì dùng `Notice`, lỗi tải cả một khối thì dùng `LoadError`.
 * @param onRetry chỉ truyền khi làm lại là an toàn (không truyền cho đặt mua, trả tiền trừ khi giữ nguyên `requestId`)
 */
export function ErrorNotice({ error, onRetry, message, children }: BodyProps & { onRetry?: () => void }) {
  const action = useErrorAction(error, onRetry !== undefined);
  const hasButton = action !== null && action !== 'askOwnerTopup';
  return (
    <Notice tone="error">
      <ErrorBody error={error} message={message} action={action}>
        {children}
      </ErrorBody>
      {hasButton ? (
        <span className="mt-2 flex">
          <ErrorActionButton action={action} onRetry={onRetry} keepPage />
        </span>
      ) : null}
    </Notice>
  );
}

/**
 * Lỗi trong hộp thoại (`ConfirmDialog`, `FormDialog`): chữ đỏ, kèm nút đi xử lý và mã hỗ trợ như `ErrorNotice`. `error` là lỗi của api, hay chuỗi của một
 * câu kiểm tại chỗ. Không có nút Thử lại: nút xác nhận của hộp chính là chỗ bấm lại.
 */
export function DialogError({ error }: { error: unknown }) {
  const action = useErrorAction(error, false);
  if (!error) return null;
  return (
    <div role="alert" className="text-sm text-negative">
      {typeof error === 'string' ? error : <ErrorBody error={error} action={action} />}
      {action !== null && action !== 'askOwnerTopup' ? (
        <span className="mt-2 flex">
          <ErrorActionButton action={action} keepPage />
        </span>
      ) : null}
    </div>
  );
}
