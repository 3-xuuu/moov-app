/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';

/**
 * Giá trên nút dùng AI: số kèm icon Kim cương, để em biết bấm vào là tốn. `alt` giữ chữ "Kim cương" cho trình đọc màn hình.
 * `label` là chữ của nút: chữ, dấu "·" và giá nằm chung một khối, khoảng cách không phụ thuộc kiểu flex của nút.
 */
export function GemCost({ cost, label }: { cost: number; label?: string }) {
  const t = useTranslations('student.ai');
  return (
    <span className="inline-flex items-center justify-center gap-1.5">
      {label ? (
        <>
          <span>{label}</span>{' '}
          <span>·</span>{' '}
        </>
      ) : null}
      <span>{cost}</span>{' '}
      <img src="/site/icon-gem.webp" alt={t('gem')} width={24} height={24} className="size-6 shrink-0" />
    </span>
  );
}
