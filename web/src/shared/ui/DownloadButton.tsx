'use client';

import { useMutation } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import { apiDownload } from '@/shared/api/http';
import { Button } from './Button';
import { Notice } from './Notice';
import { useErrorMessage } from './useErrorMessage';

/**
 * Nút tải file từ api. Lỗi (hết hạn mức, lô không có mã để in) hiện ngay dưới nút bằng câu báo lỗi của app, không dẫn
 * người dùng sang một trang JSON.
 */
export function DownloadButton({
  path,
  label,
  pendingLabel,
  variant,
  icon,
  className,
}: {
  path: string;
  label: string;
  pendingLabel: string;
  variant?: 'secondary' | 'primary' | 'credit';
  icon?: ReactNode;
  /** Cho nút (ví dụ `w-full`). */
  className?: string;
}) {
  const errorText = useErrorMessage();
  const download = useMutation({
    mutationFn: () => apiDownload(path),
    onSuccess: ({ blob, filename }) => {
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = filename;
      link.click();
      // Trình duyệt cần một nhịp để bắt đầu lưu trước khi thu hồi địa chỉ tạm.
      setTimeout(() => URL.revokeObjectURL(url), 10_000);
    },
  });
  return (
    <div className="flex flex-col gap-2">
      <Button variant={variant} className={className} onClick={() => download.mutate()} pending={download.isPending}>
        {icon}
        {download.isPending ? pendingLabel : label}
      </Button>
      {download.isError ? <Notice tone="error">{errorText(download.error)}</Notice> : null}
    </div>
  );
}
