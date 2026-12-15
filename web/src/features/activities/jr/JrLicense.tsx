import { useTranslations } from 'next-intl';
import { jrBase } from './jrHost';

/** Câu bản quyền trong `LICENSE` của ScratchJr ở commit ghim (`tools/jr-build/dist/jr/LICENSE-ScratchJr.txt`). */
const COPYRIGHT = 'Copyright (c) 2016, Massachusetts Institute of Technology. All rights reserved.';

/**
 * "Giấy phép" của Sân khấu Bé (J3). Trình soạn là bản sửa của ScratchJr (BSD-3-Clause): giấy phép đòi giữ thông báo bản quyền và toàn văn giấy phép trong tài liệu đi kèm bản phân phối.
 * Hai file nằm sẵn trong gói đang chạy (`tools/jr-build` chép vào `/jr/<phiên bản>/`): `LICENSE-ScratchJr.txt` (nguyên văn) và `NOTICE.txt` (thay đổi của Moov, phần mềm kèm theo,
 * nhãn hiệu). Theo BSD không phải công bố mã nguồn (khác GPL của Sân khấu Khối), nhưng vẫn ghi nguồn gốc. Không dùng tên "ScratchJr" để quảng bá (điều 3 của giấy phép): chỉ nêu trong
 * phần ghi công này.
 */
export function JrLicense({ compact = false }: { compact?: boolean }) {
  const t = useTranslations('student.learn.jr');
  // Vùng bấm tối thiểu 44px (giao diện trẻ em, AGENTS.md mục Web).
  const link = 'inline-flex min-h-11 items-center font-semibold text-accent-ink underline';
  const base = jrBase();
  return (
    <details className={`rounded-lg border border-control px-3 ${compact ? 'text-xs' : 'text-sm'}`}>
      <summary className={`cursor-pointer font-medium ${compact ? 'py-1' : 'py-3'}`}>{t('licenseTitle')}</summary>
      <div className="flex flex-col gap-2 pb-3 text-muted">
        <p>{t('licenseBody')}</p>
        {/* Thông báo bản quyền giữ NGUYÊN VĂN (điều kiện của BSD-3), không dịch. */}
        <p lang="en" className="font-mono text-xs">{COPYRIGHT}</p>
        <ul className="flex flex-col gap-1">
          <li>
            <a href={`${base}LICENSE-ScratchJr.txt`} target="_blank" rel="noreferrer" className={link}>
              {t('licenseText')}
            </a>
          </li>
          <li>
            <a href={`${base}NOTICE.txt`} target="_blank" rel="noreferrer" className={link}>
              {t('licenseNotice')}
            </a>
          </li>
        </ul>
      </div>
    </details>
  );
}
