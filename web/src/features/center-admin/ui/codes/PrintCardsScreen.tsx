'use client';

import { useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { DownloadButton } from '@/shared/ui/DownloadButton';
import { DownloadIcon, ShieldIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { Switch } from '@/shared/ui/Switch';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useNow } from '@/shared/useNow';
import { findWorld, planetImage } from '@/shared/worlds';
import { useAdminSession } from '../AdminContext';
import { batchNumber } from '../CodesScreen';

type Batch = components['schemas']['BatchView'];
type CardLang = 'vi' | 'en';

const COLUMNS = 2;
const ROWS = 5;
const PER_PAGE = COLUMNS * ROWS;
/** Trần của api (`CodeExportController.PDF_MAX_CARDS`): lô lớn hơn chỉ tải được Excel. Đổi ở api thì đổi ở đây và ở `printPage.limitNote`. */
const MAX_CARDS = 2000;
/** Khớp `CodeExportController.INSTRUCTION_MAX`. */
const INSTRUCTION_MAX = 80;
/** Mã mẫu cho bản xem trước: KHÔNG phải mã thật (mã là bí mật, xem mã thật phải ghi nhật ký). */
const SAMPLE_CODES = ['47UN-JFNH-JTAM-XN62', 'X86F-JAQ6-HRLC-WM2M', '8AJ9-8BKL-FPFJ-ZJ57', 'VK42-PAJC-WV29-6B4R', 'BVA4-MR4Q-FH8Q-UBHC'];
/** Cỡ chữ trong PDF tính bằng pt trên trang rộng 595pt: xem trước dùng đơn vị theo bề rộng tờ giấy (`cqw`) nên co giãn đúng tỉ lệ. */
const PAGE_PT = 595;
const cq = (pt: number) => `${((pt / PAGE_PT) * 100).toFixed(3)}cqw`;

/**
 * Thẻ in của một lô (Figma V5-09): bên trái xem trước tờ A4 (10 thẻ), bên phải các tuỳ chọn (ảnh thế giới, đường cắt, ngôn ngữ,
 * dòng hướng dẫn) và nút tải PDF. Xem trước chỉ dùng mã mẫu; PDF mang mã thật của lô nên việc tải ghi nhật ký (api).
 */
export function PrintCardsScreen({ batchId }: { batchId: string }) {
  const t = useTranslations('centerAdmin.codes.printPage');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const batch = useQuery({ queryKey: ['admin', 'code-batch', batchId], queryFn: () => api.get<Batch>(`/api/admin/code-batches/${batchId}`) });
  useShellCrumb(batch.data ? t('crumb', { number: batchNumber(batch.data.number) }) : null);

  if (batch.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (batch.isError) {
    return (
      <div className="flex max-w-[420px] flex-col items-start gap-3">
        <Notice tone="error">{errorText(batch.error)}</Notice>
        <Button onClick={() => batch.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }
  return <PrintEditor batch={batch.data} />;
}

function PrintEditor({ batch }: { batch: Batch }) {
  const t = useTranslations('centerAdmin.codes.printPage');
  const tDetail = useTranslations('centerAdmin.codes.detail');
  const session = useAdminSession();
  const world = batch.courseWorld ? findWorld(batch.courseWorld) : undefined;
  const [showWorld, setShowWorld] = useState(true);
  const [cutLines, setCutLines] = useState(true);
  const [lang, setLang] = useState<CardLang>('vi');
  // null là "dùng câu mặc định của ngôn ngữ đang chọn": đổi ngôn ngữ thì câu mặc định đổi theo, câu tự gõ thì giữ nguyên.
  const [custom, setCustom] = useState<string | null>(null);

  const available = batch.counts?.available ?? 0;
  const pages = Math.max(1, Math.ceil(available / PER_PAGE));
  const tooMany = available > MAX_CARDS;
  const defaultInstruction = t(`card.${lang}.instruction`);
  // Ô trống hoặc chỉ khoảng trắng là "dùng câu mặc định" (api cũng làm vậy): xem trước phải in đúng câu sẽ ra PDF.
  const typed = custom ?? defaultInstruction;
  const instruction = typed.trim() === '' ? defaultInstruction : typed.trim();

  const query = new URLSearchParams({ world: String(showWorld && world !== undefined), cutLines: String(cutLines), lang });
  if (custom !== null && custom.trim() !== '') query.set('instruction', custom.trim());

  return (
    <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_340px]">
      <div className="min-w-0 rounded-[var(--radius-card)] bg-raised p-4 lg:p-6">
        <Link href={`/admin/codes/${batch.id}`} className="inline-flex items-center gap-1 text-sm font-semibold text-accent-ink hover:underline">
          ← {t('back', { number: batchNumber(batch.number) })}
        </Link>
        <PagePreview batch={batch} pages={pages} cards={Math.min(PER_PAGE, available)} showWorld={showWorld} worldImage={world ? planetImage(world) : null} cutLines={cutLines} lang={lang} instruction={instruction} centerName={session.name} slug={session.slug} />
        <p className="mt-3 text-center text-xs text-muted">{t('sampleNote')}</p>
      </div>

      <aside className="flex flex-col gap-4 rounded-[var(--radius-card)] border border-border bg-surface p-5">
        <div>
          <h1 className="text-xl leading-7 font-bold">{t('title', { number: batchNumber(batch.number) })}</h1>
          <p className="mt-1 text-sm text-muted">{available > 0 ? t('subtitle', { count: available, pages, perPage: PER_PAGE }) : t('empty')}</p>
        </div>

        <div className="flex flex-col divide-y divide-rule">
          <Switch label={t('world')} checked={showWorld && world !== undefined} onChange={setShowWorld} disabled={world === undefined} hint={world === undefined ? t('noWorld') : undefined} />
          <Switch label={t('cutLines')} checked={cutLines} onChange={setCutLines} />
          <div className="flex min-h-11 items-center justify-between gap-4 py-1">
            <span id="print-lang-label" className="text-[15px] font-medium">
              {t('language')}
            </span>
            <div role="group" aria-labelledby="print-lang-label" className="inline-flex rounded-[var(--radius-control)] bg-raised p-1">
              {(['vi', 'en'] as const).map((value) => (
                <button
                  key={value}
                  type="button"
                  aria-pressed={lang === value}
                  onClick={() => setLang(value)}
                  className={`h-8 min-w-11 rounded-[6px] px-3 text-sm font-semibold focus-visible:outline-2 focus-visible:outline-accent ${lang === value ? 'bg-surface text-ink shadow-sm' : 'text-muted hover:text-ink'}`}
                >
                  {value.toUpperCase()}
                </button>
              ))}
            </div>
          </div>
        </div>

        <TextField label={t('instruction')} value={typed} placeholder={defaultInstruction} maxLength={INSTRUCTION_MAX} onChange={(event) => setCustom(event.target.value)} />

        <Notice>{tooMany ? t('tooMany', { count: available, max: MAX_CARDS }) : t('limitNote', { max: MAX_CARDS })}</Notice>
        <p className="flex items-start gap-2 rounded-[var(--radius-card)] bg-pill-warning-bg px-4 py-3 text-sm text-pill-warning-ink">
          <span className="mt-0.5 flex-none">
            <ShieldIcon />
          </span>
          {t('secretNote')}
        </p>

        <div className="mt-auto">
          {available > 0 && !tooMany ? (
            <DownloadButton
              path={`/api/admin/code-batches/${batch.id}/cards.pdf?${query.toString()}`}
              label={t('download', { count: available })}
              pendingLabel={tDetail('downloading')}
              variant="primary"
              icon={<DownloadIcon />}
              className="h-12 w-full"
            />
          ) : (
            <Button variant="primary" className="h-12 w-full" disabled>
              <DownloadIcon />
              {t('download', { count: available })}
            </Button>
          )}
        </div>
      </aside>
    </div>
  );
}

/** Tờ A4 (2 cột x 5 hàng) thu nhỏ, đúng bố cục của PDF (`CodeExportWriter`): tên trung tâm, hành tinh, khoá, QR, mã hai dòng, hạn, dòng hướng dẫn, link. */
function PagePreview({
  batch,
  pages,
  cards,
  showWorld,
  worldImage,
  cutLines,
  lang,
  instruction,
  centerName,
  slug,
}: {
  batch: Batch;
  pages: number;
  /** Số thẻ của trang 1 (tối đa 10): lô nhỏ thì tờ giấy cũng ít thẻ như PDF. */
  cards: number;
  showWorld: boolean;
  worldImage: string | null;
  cutLines: boolean;
  lang: CardLang;
  instruction: string;
  centerName: string;
  slug: string;
}) {
  const t = useTranslations('centerAdmin.codes.printPage');
  const format = useFormatter();
  const now = useNow();
  // Ngày in theo lịch của trình duyệt; PDF dùng múi giờ của trung tâm nên có thể lệch một ngày quanh nửa đêm.
  const printed = now === null ? '' : format.dateTime(new Date(now), { day: '2-digit', month: '2-digit', year: 'numeric' });
  const validity = batch.expiresAt
    ? t(`card.${lang}.validUntil`, { date: format.dateTime(new Date(batch.expiresAt), { day: '2-digit', month: '2-digit', year: 'numeric' }) })
    : t(`card.${lang}.validMonths`, { n: batch.durationMonths ?? 0 });

  return (
    <div className="mx-auto mt-4 w-full max-w-[640px]">
      {/* Khung tờ giấy là "container" của đơn vị cqw: phải là phần tử CHA của mọi thứ dùng cqw (kể cả lề), không phải chính nó. */}
      <div className="aspect-[210/297] w-full bg-white shadow-md" style={{ containerType: 'inline-size' }}>
        <div className="grid h-full grid-cols-2 grid-rows-5" style={{ padding: cq(28.35) }}>
          {Array.from({ length: cards }, (_, index) => (
            <Card
              key={index}
              code={SAMPLE_CODES[index % SAMPLE_CODES.length]}
              centerName={centerName}
              courseTitle={batch.courseTitle ?? ''}
              validity={validity}
              instruction={instruction}
              codeLabel={t(`card.${lang}.code`)}
              linkPrefix={t(`card.${lang}.link`)}
              link={`${slug}.app.moovpark.com/activate`}
              worldImage={showWorld ? worldImage : null}
              cutLines={cutLines}
            />
          ))}
        </div>
      </div>
      <p className="mt-2 text-center text-[11px] text-muted">
        {t(`card.${lang}.footer`, { page: 1, pages, number: batchNumber(batch.number), date: printed })}
      </p>
    </div>
  );
}

function Card({
  code,
  centerName,
  courseTitle,
  validity,
  instruction,
  codeLabel,
  linkPrefix,
  link,
  worldImage,
  cutLines,
}: {
  code: string;
  centerName: string;
  courseTitle: string;
  validity: string;
  instruction: string;
  codeLabel: string;
  linkPrefix: string;
  link: string;
  worldImage: string | null;
  cutLines: boolean;
}) {
  return (
    <div className={`relative min-w-0 overflow-hidden ${cutLines ? 'border border-dashed border-control' : ''}`} style={{ padding: `${cq(8)} ${cq(12)} ${cq(5)}`, lineHeight: 1.15 }}>
      <p className="truncate font-bold" style={{ fontSize: cq(10.5), maxWidth: worldImage ? '75%' : '100%' }}>
        {centerName}
      </p>
      <p className="truncate text-muted" style={{ fontSize: cq(9), maxWidth: worldImage ? '75%' : '100%' }}>
        {courseTitle}
      </p>
      {worldImage ? (
        // eslint-disable-next-line @next/next/no-img-element -- hành tinh tĩnh trong public, không qua image optimizer
        <img src={worldImage} alt="" className="absolute object-contain" style={{ width: cq(34), height: cq(34), top: cq(8), right: cq(12) }} />
      ) : null}
      <div className="flex" style={{ marginTop: cq(5), gap: cq(14) }}>
        <QrPlaceholder size={cq(86)} />
        <div className="min-w-0">
          <p className="text-muted" style={{ fontSize: cq(7.5) }}>
            {codeLabel}
          </p>
          <p className="font-bold" style={{ fontSize: cq(14), lineHeight: 1.2, marginTop: cq(2) }}>
            {code.slice(0, 9)}
            <br />
            {code.slice(10)}
          </p>
          <p className="text-muted" style={{ fontSize: cq(7.5), marginTop: cq(4) }}>
            {validity}
          </p>
        </div>
      </div>
      <p className="truncate text-muted" style={{ fontSize: cq(7), marginTop: cq(3) }}>
        {instruction}
      </p>
      <p className="truncate" style={{ fontSize: cq(6.5) }}>
        {linkPrefix} <strong>{link}</strong>
      </p>
    </div>
  );
}

/** Ô vuông giống mã QR (chỉ để chiếm chỗ trong bản xem trước; QR thật có trong PDF và mang mã thật). */
function QrPlaceholder({ size }: { size: string }) {
  const cells = 15;
  // Ba mắt định vị (vòng 5x5 và chấm giữa), phần còn lại là hình cố định (không ngẫu nhiên: không lệch giữa server và trình duyệt).
  const finder = (x: number, y: number, fx: number, fy: number) => {
    const lx = x - fx;
    const ly = y - fy;
    if (lx < 0 || lx > 4 || ly < 0 || ly > 4) return null;
    return lx === 0 || lx === 4 || ly === 0 || ly === 4 || (lx === 2 && ly === 2);
  };
  const filled = (x: number, y: number) => {
    const eye = finder(x, y, 0, 0) ?? finder(x, y, 10, 0) ?? finder(x, y, 0, 10);
    return eye ?? (x * 7 + y * 13 + x * y) % 3 === 0;
  };
  return (
    <svg aria-hidden="true" viewBox={`0 0 ${cells} ${cells}`} className="flex-none" style={{ width: size, height: size }} shapeRendering="crispEdges">
      {Array.from({ length: cells * cells }, (_, i) => ({ x: i % cells, y: Math.floor(i / cells) })).map(({ x, y }) =>
        filled(x, y) ? <rect key={`${x}-${y}`} x={x} y={y} width="1" height="1" fill="currentColor" /> : null,
      )}
    </svg>
  );
}
