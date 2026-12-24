/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';

/** Giá trên nút dùng AI: số kèm icon Kim cương, để em biết bấm vào là tốn. `alt` giữ chữ "Kim cương" cho trình đọc màn hình. */
export function GemCost({ cost }: { cost: number }) {
  const t = useTranslations('student.ai');
  return (
    <span className="inline-flex shrink-0 items-center gap-1 whitespace-nowrap">
      {cost}{' '}
      <img src="/site/icon-gem.webp" alt={t('gem')} width={24} height={24} className="size-6 shrink-0" />
    </span>
  );
}
