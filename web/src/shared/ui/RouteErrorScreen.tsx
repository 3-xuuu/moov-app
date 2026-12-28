'use client';

import { useTranslations } from 'next-intl';
import { useRouter } from 'next/navigation';
import { startTransition } from 'react';
import { API_UNAVAILABLE } from '@/shared/api/apiFetch';
import { isApiError } from '@/shared/api/http';
import { ErrorScreen, type ErrorAction, type ErrorSkin } from './ErrorScreen';

/** Lỗi của Server Component khi api không trả lời: trình duyệt chỉ còn thấy `digest`. */
const isUnavailable = (error: unknown) => (error as { digest?: unknown } | null)?.digest === API_UNAVAILABLE;

/** Lỗi này thuộc loại nào trong ba loại "không phải do người dùng": mất mạng, đang cập nhật (deploy), hay lỗi của app. */
export function failureKind(error: unknown): 'error' | 'updating' | 'offline' {
  if (typeof navigator !== 'undefined' && navigator.onLine === false) return 'offline';
  if (isApiError(error, 'NETWORK')) return 'offline';
  if (isApiError(error) && [502, 503, 504].includes(error.status)) return 'updating';
  if (isUnavailable(error)) return 'updating';
  // Deploy xong, tab cũ xin một mảnh JS không còn nữa: chỉ tải lại cả trang mới hết.
  if (error instanceof Error && error.name === 'ChunkLoadError') return 'updating';
  return 'error';
}

type Props = {
  skin: ErrorSkin;
  error: unknown;
  /** Làm lại việc vừa hỏng (không dùng khi đang cập nhật: lúc đó tải lại cả trang). */
  onRetry: () => void;
  /** Mã hỗ trợ; không có thì không hiện dòng mã. */
  code?: string;
  secondary?: ErrorAction;
  frame?: 'page' | 'block';
};

export function FailureScreen({ skin, error, onRetry, code, secondary, frame }: Props) {
  const t = useTranslations('errorScreen');
  const tCommon = useTranslations('common');
  const kind = failureKind(error);
  return (
    <ErrorScreen
      skin={skin}
      frame={frame}
      kind={kind}
      title={t(`${kind}.title`)}
      body={t(skin === 'kid' ? `${kind}.kidBody` : `${kind}.body`)}
      code={code ? t('code', { code }) : undefined}
      action={kind === 'updating' ? { label: t('reload'), onClick: () => window.location.reload() } : { label: tCommon('retry'), onClick: onRetry }}
      secondary={secondary}
    />
  );
}

/** Ruột của mọi `error.tsx`. `digest` của Next là mã hỗ trợ (có trong log máy chủ); lỗi chỉ ở trình duyệt thì không có. */
export function RouteErrorScreen({
  skin,
  home,
  error,
  reset,
  frame,
}: {
  skin: ErrorSkin;
  home: string;
  error: Error & { digest?: string };
  reset: () => void;
  frame?: 'page' | 'block';
}) {
  const t = useTranslations('errorScreen');
  const router = useRouter();
  return (
    <FailureScreen
      skin={skin}
      frame={frame}
      error={error}
      // `reset` chỉ dựng lại phía trình duyệt; lỗi của Server Component cần `refresh` để hỏi lại máy chủ. Mất mạng thì không `refresh`: nó sẽ
      // chuyển cả trang sang trang lỗi của trình duyệt.
      onRetry={() =>
        startTransition(() => {
          if (failureKind(error) !== 'offline') router.refresh();
          reset();
        })
      }
      code={isUnavailable(error) ? '503' : (error.digest ?? (failureKind(error) === 'error' ? '500' : undefined))}
      // `hard`: tải lại cả trang, vì lỗi có thể nằm ở chính khung của trang đang đứng.
      secondary={{ label: t('home'), href: home, hard: true }}
    />
  );
}
