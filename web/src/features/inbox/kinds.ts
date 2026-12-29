import type { useFormatter, useTranslations } from 'next-intl';
import { orderMoney } from '@/features/payments/money';
import { viOrEn } from '@/i18n/config';
import { formatBytes } from '@/shared/formatBytes';
import type { CenterRole } from '@/features/center-admin/ui/AdminContext';
import { AlertIcon, BellIcon, BookIcon, HomeIcon, ImageIcon, ListIcon, MailIcon, ReceiptIcon, StageIcon, WalletIcon } from '@/shared/ui/icons';
import type { InboxArea, InboxItem } from './useInbox';

/**
 * Bảng loại thông báo của nhân sự: icon, chữ và nơi bấm vào thì tới, theo `kind` và `params` của api. Thêm loại mới: thêm một mục vào
 * `CENTER_KINDS` hay `MOOV_KINDS`, thêm câu ở `centerAdmin.inbox.kind.*` (đủ 6 tiếng) hay `moovAdmin.inbox.kind.*` (vi, en). Loại web chưa
 * biết vẫn hiện một dòng chung, không có link. `params` có thể thiếu hay lạ: thiếu phần nào thì bỏ phần đó, không đoán số.
 */
type Translate = ReturnType<typeof useTranslations>;
type Formatter = ReturnType<typeof useFormatter>;

export type KindView = {
  icon: typeof BellIcon;
  /** `alert`: việc hỏng hay tiền lệch. */
  tone: 'normal' | 'alert';
  title: string;
  body: string | null;
  href: string | null;
  /** Người gửi của thông báo tự soạn; có nó thì nội dung là chữ người viết (giữ xuống dòng). */
  from?: string;
};

export type KindContext = {
  item: InboxItem;
  /** Chữ trong nhóm hộp thư của khu (`INBOX_MESSAGES`). */
  t: Translate;
  format: Formatter;
  locale: string;
  /** Câu cho mã lỗi của một lượt AI; null khi không có câu riêng. */
  jobError: (code: string) => string | null;
};

type Describe = (context: KindContext) => KindView;

const rawParam = (params: unknown, key: string): unknown => (params !== null && typeof params === 'object' && key in params ? (params as Record<string, unknown>)[key] : undefined);

const param = (context: KindContext, key: string): unknown => rawParam(context.item.params, key);

function stringParam(params: unknown, key: string): string | null {
  const value = rawParam(params, key);
  return typeof value === 'string' && value !== '' ? value : null;
}

const text = (context: KindContext, key: string): string | null => stringParam(context.item.params, key);

function num(context: KindContext, key: string): number | null {
  const value = param(context, key);
  return typeof value === 'number' && Number.isFinite(value) ? value : null;
}

/** Id đi vào đường dẫn: chỉ nhận chữ, số và gạch (uuid). */
function id(context: KindContext, key: string): string | null {
  const value = text(context, key);
  return value && /^[A-Za-z0-9-]+$/.test(value) ? value : null;
}

/** Tiền theo đơn vị nhỏ nhất của api (VND x 100 hay cent USD); thiếu số hay loại tiền thì không hiện. */
function money(context: KindContext, amountKey: string): string | null {
  const currency = text(context, 'currency');
  const amount = num(context, amountKey);
  if ((currency !== 'VND' && currency !== 'USD') || amount === null) return null;
  const value = orderMoney(currency, amount);
  return value ? context.format.number(value.value, { style: 'currency', currency: value.currency }) : null;
}

/** @param dateOnly giá trị là ngày không giờ (`2026-12-31`): đọc theo UTC để không lùi một ngày ở múi giờ âm. */
function date(context: KindContext, key: string, dateOnly = false): string | null {
  const value = text(context, key);
  const parsed = value ? new Date(value) : null;
  if (!parsed || Number.isNaN(parsed.getTime())) return null;
  return context.format.dateTime(parsed, { dateStyle: 'medium', ...(dateOnly ? { timeZone: 'UTC' } : {}) });
}

const join = (...parts: (string | null)[]): string | null => parts.filter(Boolean).join(' · ') || null;

const view = (icon: KindView['icon'], title: string, body: string | null, href: string | null, tone: KindView['tone'] = 'normal'): KindView => ({ icon, title, body, href, tone });

/** Loại gộp: chữ theo `count`, không có params. */
const grouped =
  (kind: string, icon: KindView['icon'], href: string): Describe =>
  ({ item, t }) =>
    view(icon, t(`kind.${kind}.title`, { n: item.count ?? 1 }), null, href);

// ── Lượt AI ─────────────────────────────────────────────────────────────────

const JOB_KINDS = ['GENERATE', 'OUTLINE', 'COURSE', 'TRANSLATE', 'TTS', 'EXAM'] as const;
/** Việc soạn bài từ nguồn của giáo viên. */
const COMPOSES = ['GENERATE', 'OUTLINE', 'COURSE', 'EXAM'] as const;

/** Trang thấy được kết quả của lượt AI: đúng màn đã bấm chạy, kèm `?job=` để màn tải lại lượt đó. */
function jobHref(context: KindContext): string {
  const kind = text(context, 'jobKind');
  const job = id(context, 'jobId');
  const course = id(context, 'courseId');
  const lesson = id(context, 'lessonId');
  const query = job ? `?job=${job}` : '';
  const coursePage = course ? `/admin/courses/${course}` : '/admin/courses';
  if (kind === 'GENERATE') return course && lesson ? `${coursePage}/lessons/${lesson}/ai${query}` : '/admin/ai';
  // Không có courseId là đang tạo khoá MỚI.
  if (kind === 'OUTLINE' || kind === 'COURSE') return `${course ? coursePage : '/admin/courses/new'}/ai${query}`;
  if (kind === 'TRANSLATE') return course ? `${coursePage}/translate${query}` : coursePage;
  if (kind === 'EXAM') return course ? `${coursePage}/ai-exam${query}` : coursePage;
  // Giọng đọc (TTS) xem ở trang khoá; loại chưa biết cũng vậy.
  return coursePage;
}

function aiJob(context: KindContext, failed: boolean): KindView {
  const { t } = context;
  const kind = JOB_KINDS.find((known) => known === text(context, 'jobKind')) ?? 'OTHER';
  const job = t(`kind.AI.job.${kind}`);
  const course = text(context, 'courseTitle');
  if (failed) {
    const code = text(context, 'errorCode');
    // `FAILED` là hỏng không rõ lý do, và câu của nó khuyên bổ sung nguồn: chỉ đúng với việc soạn bài.
    const unclear = code === null || (code === 'FAILED' && !COMPOSES.some((known) => known === kind));
    const reason = (unclear ? null : context.jobError(code)) ?? t('kind.AI.failedReason');
    return view(AlertIcon, t('kind.AI.failed', { job }), join(course, reason), jobHref(context), 'alert');
  }
  const failedItems = num(context, 'failedItems') ?? 0;
  if (failedItems > 0) {
    return view(AlertIcon, t('kind.AI.partial', { job }), join(course, t('kind.AI.failedItems', { n: failedItems })), jobHref(context), 'alert');
  }
  return view(BookIcon, t('kind.AI.done', { job }), course, jobHref(context));
}

/**
 * Thông báo Moov soạn gửi nhân sự trung tâm: hai bản chữ trong `params`, người dùng tiếng Việt thấy bản vi, mọi ngôn ngữ khác thấy bản en.
 * Hàm này dựng cả dòng trong hộp thư lẫn khung xem trước ở màn soạn. Chữ thuần, không có đường mở.
 */
export function announcementView(params: unknown, locale: string, fallbackTitle: string): KindView {
  const pick = (vi: string, en: string) => {
    const keys = viOrEn(locale) === 'vi' ? [vi, en] : [en, vi];
    return keys.map((key) => stringParam(params, key)).find((value) => value !== null) ?? null;
  };
  return { icon: MailIcon, tone: 'normal', title: pick('title', 'titleEn') ?? fallbackTitle, body: pick('body', 'bodyEn'), href: null, from: 'Moov' };
}

// ── Khu trung tâm ───────────────────────────────────────────────────────────

const CENTER_KINDS: Record<string, Describe> = {
  ORDER_PAID: (context) => {
    const ref = text(context, 'ref');
    return view(ReceiptIcon, context.t('kind.ORDER_PAID.title'), join(text(context, 'productName'), money(context, 'amountMinor'), ref ? context.t('kind.ORDER_PAID.ref', { ref }) : null), '/admin/shop');
  },
  INQUIRY_NEW: grouped('INQUIRY_NEW', MailIcon, '/admin/shop/inquiries'),
  CAPSTONE_WAITING: grouped('CAPSTONE_WAITING', StageIcon, '/admin/capstones'),
  CERTIFICATE_WAITING: grouped('CERTIFICATE_WAITING', ListIcon, '/admin/certificates'),
  WRITING_WAITING: grouped('WRITING_WAITING', ListIcon, '/admin/exam-writings'),
  AI_JOB_DONE: (context) => aiJob(context, false),
  AI_JOB_FAILED: (context) => aiJob(context, true),
  TOPUP_PAID: (context) => {
    const credits = num(context, 'credits');
    const balance = num(context, 'balanceAfter');
    return view(
      WalletIcon,
      context.t('kind.TOPUP_PAID.title'),
      join(
        credits === null ? null : context.t('kind.TOPUP_PAID.credits', { n: credits }),
        money(context, 'amountMinor'),
        balance === null ? null : context.t('kind.TOPUP_PAID.balance', { n: balance }),
      ),
      '/admin/wallet',
    );
  },
  CREDIT_LOW: (context) => {
    const balance = num(context, 'balance');
    return view(WalletIcon, context.t('kind.CREDIT_LOW.title'), balance === null ? null : context.t('kind.CREDIT_LOW.body', { n: balance }), '/admin/wallet/topup', 'alert');
  },
  MIN_TOPUP_DUE: (context) => {
    const done = num(context, 'toppedUpCredits');
    const required = num(context, 'requiredCredits');
    const deadline = date(context, 'deadline', true);
    return view(
      WalletIcon,
      context.t(param(context, 'blocked') === true ? 'kind.MIN_TOPUP_DUE.blocked' : 'kind.MIN_TOPUP_DUE.title'),
      join(
        done === null || required === null ? null : context.t('kind.MIN_TOPUP_DUE.progress', { done, required }),
        deadline ? context.t('kind.MIN_TOPUP_DUE.deadline', { date: deadline }) : null,
      ),
      '/admin/wallet',
      'alert',
    );
  },
  // Gói dung lượng mua ở Ví (`QuotaCard`), không phải ở Thư viện media.
  STORAGE_EXPIRING: (context) => {
    const bytes = num(context, 'bytes');
    const expires = date(context, 'expiresAt');
    return view(
      ImageIcon,
      context.t('kind.STORAGE_EXPIRING.title'),
      join(bytes === null ? null : formatBytes(context.format, bytes), expires ? context.t('kind.STORAGE_EXPIRING.expires', { date: expires }) : null),
      '/admin/wallet',
      'alert',
    );
  },
  PAYMENT_MISMATCH: (context) => mismatch(context, '/admin/shop'),
  ANNOUNCEMENT: (context) => announcementView(context.item.params, context.locale, context.t('kind.OTHER')),
};

function mismatch(context: KindContext, href: string): KindView {
  const expected = money(context, 'expectedMinor');
  const got = money(context, 'gatewayMinor');
  return view(
    AlertIcon,
    context.t('kind.PAYMENT_MISMATCH.title'),
    join(
      text(context, 'provider'),
      expected ? context.t('kind.PAYMENT_MISMATCH.expected', { amount: expected }) : null,
      got ? context.t('kind.PAYMENT_MISMATCH.got', { amount: got }) : null,
    ),
    href,
    'alert',
  );
}

// ── Khu Moov admin ──────────────────────────────────────────────────────────

/** Màn Đơn nạp mặc định chỉ có đơn nạp code: đơn loại khác phải kèm `kind` mới thấy. */
const topupsOf = (context: KindContext): string => {
  const center = id(context, 'centerId');
  const kind = text(context, 'orderKind');
  const query = new URLSearchParams();
  if (center) query.set('center', center);
  if (kind === 'STUDENT_AI' || kind === 'COURSE') query.set('kind', kind);
  return query.size > 0 ? `/moov-admin/topups?${query.toString()}` : '/moov-admin/topups';
};

function countryName(locale: string, code: string | null): string | null {
  if (!code) return null;
  try {
    return new Intl.DisplayNames([locale], { type: 'region' }).of(code) ?? code;
  } catch {
    return code;
  }
}

const MOOV_KINDS: Record<string, Describe> = {
  CENTER_REGISTERED: (context) => {
    const center = id(context, 'centerId');
    return view(
      HomeIcon,
      context.t('kind.CENTER_REGISTERED.title'),
      // Tên trung tâm đã đứng ở dòng dưới (`centerName`); đường dẫn chỉ cần khi không có tên.
      join(context.item.centerName ? null : text(context, 'slug'), countryName(context.locale, text(context, 'billingCountry'))),
      center ? `/moov-admin/centers/${center}` : '/moov-admin/centers',
    );
  },
  TOPUP_LARGE: (context) => {
    const credits = num(context, 'credits');
    return view(WalletIcon, context.t('kind.TOPUP_LARGE.title'), join(credits === null ? null : context.t('kind.TOPUP_LARGE.credits', { n: credits }), money(context, 'amountMinor')), topupsOf(context));
  },
  PAYMENT_MISMATCH: (context) => mismatch(context, topupsOf(context)),
  AI_FAILURES: (context) => {
    const count = num(context, 'count');
    const threshold = num(context, 'threshold');
    return view(
      AlertIcon,
      context.t('kind.AI_FAILURES.title'),
      count === null || threshold === null ? null : context.t('kind.AI_FAILURES.body', { n: count, threshold }),
      '/moov-admin',
      'alert',
    );
  },
};

/** Màn chỉ chủ trung tâm mở được: giáo viên bấm vào chỉ gặp câu từ chối nên dòng không có link. */
const OWNER_PAGES = ['/admin/shop', '/admin/certificates', '/admin/wallet'];

export function describeKind(area: InboxArea, context: KindContext, role: CenterRole | null): KindView {
  const table = area === 'moov' ? MOOV_KINDS : CENTER_KINDS;
  const kind = context.item.kind ?? '';
  if (!Object.hasOwn(table, kind)) return view(BellIcon, context.t('kind.OTHER'), null, null);
  const result = table[kind](context);
  const { href } = result;
  const refused = role === 'TEACHER' && href !== null && OWNER_PAGES.some((page) => href === page || href.startsWith(`${page}/`));
  return refused ? { ...result, href: null } : result;
}
