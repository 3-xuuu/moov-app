'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';

/** Tài liệu của bài không nói về chủ đề: soạn lại y nguyên chắc chắn hỏng, api chỉ nhận khi đổi chủ đề hay bỏ tài liệu. */
export const OFF_TOPIC = 'TOPIC_NOT_IN_SOURCE';

/** Lý do mà câu báo mời làm một việc bằng nút: hết nút thì phải nói rõ là tạo lượt mới. */
const NEEDS_BUTTON: readonly string[] = [OFF_TOPIC, 'TYPE_FAILED'];

export function NoRetryNote({ item }: { item: Guided }) {
  const t = useTranslations('centerAdmin.aiGenerate.failureHelp');
  if (item.retryable || !NEEDS_BUTTON.includes(item.errorReason ?? '')) return null;
  return <span className="mt-0.5 block text-xs text-muted">{t('noRetry')}</span>;
}

/** Phần gợi ý của một bài lỗi (api `FailureHelp`), chung cho job sinh bài và job cả khoá. */
export type Guided = { index: number; retryable?: boolean; errorReason?: string | null; suggestedTypes?: string[]; suggestedTopics?: string[] };

export type RetryRequest = { items?: number[]; types?: Record<number, string>; topics?: Record<number, string>; dropSource?: number[] };

/** Câu báo của một bài hỏng: theo lý do cụ thể nếu có câu riêng, không thì theo mã lỗi. */
export function useFailureText() {
  const t = useTranslations('centerAdmin.aiGenerate.jobError');
  return (code: string, reason?: string | null) => {
    if (reason && t.has(`reason.${reason}`)) return t(`reason.${reason}`);
    return t.has(code) ? t(code) : t('FAILED');
  };
}

/**
 * Nút đi tiếp của một bài lỗi theo gợi ý của AI: đổi sang dạng được gợi ý; tài liệu không nói về chủ đề thì soạn về chủ đề tài liệu có dạy, hay soạn không dùng tài liệu.
 * Bấm là soạn lại ngay bài đó. Không có gợi ý hay không còn soạn lại được thì không hiện gì.
 */
export function FailureActions({ item, name, disabled, onRetry }: { item: Guided; /** Tên bài, cho trình đọc màn hình. */ name: string; disabled?: boolean; onRetry: (request: RetryRequest) => void }) {
  const t = useTranslations('centerAdmin.aiGenerate.failureHelp');
  const tType = useTranslations('centerAdmin.activityType');
  const offTopic = item.errorReason === OFF_TOPIC;
  const types = item.suggestedTypes ?? [];
  if (!item.retryable || (!offTopic && types.length === 0)) return null;
  const items = [item.index];
  const actions: { key: string; label: string; request: RetryRequest }[] = [
    ...types.map((type) => ({ key: type, label: t('switchType', { type: tType(type) }), request: { items, types: { [item.index]: type } } })),
    ...(offTopic ? (item.suggestedTopics ?? []).map((topic) => ({ key: `topic:${topic}`, label: t('useTopic', { topic }), request: { items, topics: { [item.index]: topic } } })) : []),
    ...(offTopic ? [{ key: 'noSource', label: t('noSource'), request: { items, dropSource: items } }] : []),
  ];
  return (
    <span className="flex basis-full flex-wrap gap-2">
      {actions.map((action) => (
        <Button key={action.key} className="!h-auto min-h-10 max-w-full py-1.5 text-left" disabled={disabled} aria-label={t('actionFor', { action: action.label, name })} onClick={() => onRetry(action.request)}>
          {action.label}
        </Button>
      ))}
    </span>
  );
}
