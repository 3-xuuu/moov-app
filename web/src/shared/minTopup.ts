import type { useFormatter } from 'next-intl';
import type { components } from '@/shared/api/schema';

type Wallet = components['schemas']['Wallet'];

/**
 * Tình trạng mức nạp tối thiểu để hiển thị, MỘT chỗ cho màn Ví của trung tâm và chi tiết trung tâm của Moov admin (cùng số
 * liệu `MinTopupService.status` của api). `overdue` tính lúc đọc; cờ khoá do job 02:15 bật (job bỏ qua trung tâm không
 * ACTIVE), nên quá hạn mà chưa khoá là một trạng thái riêng.
 */
export type MinTopupState = 'off' | 'exempt' | 'overdueBlocked' | 'overdueNotBlocked' | 'short' | 'ok';

export function minTopupState(wallet: Wallet): MinTopupState | null {
  const min = wallet.minTopup;
  if (!min) return null;
  if (min.exempt) return 'exempt';
  if ((min.periodCredits ?? 0) <= 0) return 'off';
  if (min.overdue) return wallet.codeIssuingBlocked && wallet.blockedReason === 'MIN_TOPUP' ? 'overdueBlocked' : 'overdueNotBlocked';
  return (min.shortfall ?? 0) > 0 ? 'short' : 'ok';
}

/** Ngày theo lịch trung tâm (`LocalDate` "2026-12-01"): đọc và in theo UTC để múi giờ của trình duyệt không làm lệch một ngày. */
export function formatLocalDate(format: ReturnType<typeof useFormatter>, value: string | undefined): string {
  return value ? format.dateTime(new Date(`${value}T00:00:00Z`), { day: '2-digit', month: '2-digit', year: 'numeric', timeZone: 'UTC' }) : '';
}
