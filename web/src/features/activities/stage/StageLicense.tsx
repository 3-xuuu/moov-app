import { useTranslations } from 'next-intl';

/**
 * "Giấy phép và mã nguồn" (GPL-3.0, Nhóm 9 S4). Trình soạn là bản sửa của TurboWarp/scratch-gui nên phải nói rõ giấy phép và chỉ nơi lấy nguồn tương ứng:
 * gói nguồn của bản đang chạy (`source.url` ở stage.lock.json, bắt buộc khi build prod) và commit gốc đã ghim. Code của app chỉ nói chuyện qua postMessage nên không thuộc GPL.
 * Rỗng `source.url` chỉ xảy ra ở dev: khi đó không hiện link tải.
 */
const SOURCE_URL = process.env.NEXT_PUBLIC_STAGE_SOURCE_URL ?? '';
const UPSTREAM_URL = process.env.NEXT_PUBLIC_STAGE_UPSTREAM ?? '';

export function StageLicense({ compact = false }: { compact?: boolean }) {
  const t = useTranslations('student.learn.stage');
  const link = 'inline-flex min-h-11 items-center font-semibold text-accent-ink underline';
  return (
    <details className={`rounded-lg border border-control px-3 ${compact ? 'py-1 text-xs' : 'py-2 text-sm'}`}>
      <summary className="cursor-pointer font-medium">{t('licenseTitle')}</summary>
      <div className="mt-2 flex flex-col gap-2 text-muted">
        <p>{t('licenseBody')}</p>
        <ul className="flex flex-col gap-1">
          <li>
            <a href="/legal/turbowarp-gpl-3.0.txt" target="_blank" rel="noreferrer" className={link}>
              {t('licenseText')}
            </a>
          </li>
          {SOURCE_URL ? (
            <li>
              <a href={SOURCE_URL} rel="noreferrer" className={link}>
                {t('licenseSource')}
              </a>
            </li>
          ) : null}
          {UPSTREAM_URL ? (
            <li>
              <a href={UPSTREAM_URL} target="_blank" rel="noreferrer" className={link}>
                {t('licenseUpstream')}
              </a>
            </li>
          ) : null}
        </ul>
      </div>
    </details>
  );
}
