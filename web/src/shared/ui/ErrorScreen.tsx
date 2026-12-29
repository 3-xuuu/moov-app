import Link from 'next/link';
import { BTN_ORANGE as SITE_BUTTON, FOCUS as SITE_FOCUS } from '@/features/public-site/ui/styles';
import { BTN_ORANGE as KID_BUTTON, CARD, FOCUS as KID_FOCUS } from '@/features/student/ui/hub/styles';
import { AlertIcon, GlobeIcon, LockIcon, RefreshIcon, SearchIcon } from './icons';

/** `site`: trang công khai; `admin`: quản trị trung tâm và Moov admin; `kid`: app học sinh (plan Nhóm 17, E1). */
export type ErrorSkin = 'site' | 'admin' | 'kid';
export type ErrorKind = 'notFound' | 'noCenter' | 'forbidden' | 'error' | 'updating' | 'offline';
/** `href` thì là link, không thì là nút. `hard`: tải lại cả trang (dùng khi router có thể đã hỏng). */
export type ErrorAction = { label: string; href?: string; onClick?: () => void; hard?: boolean };

type Props = {
  skin: ErrorSkin;
  kind: ErrorKind;
  title: string;
  body: string;
  /** Câu đã dịch, ví dụ "Mã lỗi: 404". */
  code?: string;
  action: ErrorAction;
  secondary?: ErrorAction;
  /** `page`: đứng một mình nên là `main` cao đủ màn. `block`: nằm trong khung đã có `main`. */
  frame?: 'page' | 'block';
};

const MASCOT: Record<ErrorKind, { name: string; width: number; height: number }> = {
  notFound: { name: 'empty', width: 474, height: 480 },
  noCenter: { name: 'hint', width: 268, height: 480 },
  forbidden: { name: 'wave', width: 327, height: 480 },
  error: { name: 'sad', width: 251, height: 480 },
  updating: { name: 'rocket', width: 185, height: 320 },
  offline: { name: 'sad', width: 251, height: 480 },
};

const ICON: Record<ErrorKind, () => React.ReactNode> = {
  notFound: SearchIcon,
  noCenter: SearchIcon,
  forbidden: LockIcon,
  error: AlertIcon,
  updating: RefreshIcon,
  offline: GlobeIcon,
};

const ADMIN_BUTTON =
  'inline-flex h-11 touch-manipulation items-center justify-center rounded-[var(--radius-control)] bg-primary px-5 text-sm font-medium text-white hover:bg-black focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent';
const TEXT_LINK = 'inline-flex h-11 touch-manipulation items-center justify-center rounded-lg px-4 underline underline-offset-4';

/** Mỗi skin chỉ dùng token và class đã có của khu đó, không thêm màu. */
const SKINS = {
  site: {
    scope: 'font-body text-site-text',
    box: '',
    title: 'font-display text-2xl leading-8 font-extrabold text-site-ink sm:text-[32px] sm:leading-10',
    body: 'text-base leading-6 text-site-muted',
    primary: `${SITE_BUTTON} ${SITE_FOCUS}`,
    secondary: `${TEXT_LINK} font-display font-bold text-site-navy ${SITE_FOCUS}`,
    code: 'text-site-muted',
  },
  admin: {
    scope: 'admin-scope font-body text-ink',
    box: 'rounded-[var(--radius-card)] border border-border bg-surface px-5 py-8 sm:px-8',
    title: 'text-2xl leading-8 font-semibold text-ink',
    body: 'text-sm leading-6 text-muted',
    primary: ADMIN_BUTTON,
    secondary: `${TEXT_LINK} text-sm font-medium text-accent-ink focus-visible:outline-2 focus-visible:outline-accent`,
    code: 'text-muted',
  },
  kid: {
    scope: 'kid-scope font-body text-site-text',
    box: `${CARD} px-5 py-7 sm:px-8`,
    title: 'font-display text-2xl leading-8 font-bold text-site-ink',
    body: 'text-lg leading-7 text-site-text',
    primary: KID_BUTTON,
    secondary: `${TEXT_LINK} font-display font-bold text-site-navy ${KID_FOCUS}`,
    code: 'text-site-muted',
  },
} as const;

function Action({ action, className }: { action: ErrorAction; className: string }) {
  if (!action.href) {
    return (
      <button type="button" onClick={action.onClick} className={className}>
        {action.label}
      </button>
    );
  }
  // Trang Moov ở host khác (link đầy đủ) thì là thẻ `a` thường.
  if (action.hard || /^https?:/.test(action.href)) {
    return (
      <a href={action.href} className={className}>
        {action.label}
      </a>
    );
  }
  return (
    <Link href={action.href} className={className}>
      {action.label}
    </Link>
  );
}

/**
 * Một màn lỗi: tranh, một tiêu đề, một câu nói phải làm gì, MỘT nút chính, tối đa một link phụ, dòng mã lỗi nhỏ. Không tự dịch và không có hook, nên
 * dùng được ở Server Component, Client Component và `global-error.tsx` (không có next-intl). Font do layout của khu cấp, không import ở đây: component
 * này nằm trong mọi `error.tsx`, import font sẽ làm mọi trang preload font của khu khác.
 */
export function ErrorScreen({ skin, kind, title, body, code, action, secondary, frame = 'page' }: Props) {
  const Frame = frame === 'page' ? 'main' : 'div';
  const style = SKINS[skin];
  const Icon = ICON[kind];
  const mascot = MASCOT[kind];
  return (
    <Frame
      data-error-kind={kind}
      data-skin={skin}
      className={`${style.scope} flex w-full flex-1 flex-col items-center justify-center px-4 text-center ${
        frame === 'page' ? 'min-h-dvh pt-[max(env(safe-area-inset-top),2.5rem)] pb-[max(env(safe-area-inset-bottom),2.5rem)]' : 'py-6'
      } ${skin === 'admin' && frame === 'page' ? 'bg-ground' : ''}`}
    >
      <div className={`flex w-full max-w-[480px] flex-col items-center gap-4 ${style.box}`}>
        {skin === 'admin' ? (
          <span className="grid size-14 place-items-center rounded-full bg-accent-soft text-accent-ink [&_svg]:size-7">
            <Icon />
          </span>
        ) : (
          // `lazy`: màn "không tìm thấy" được dựng kèm MỌI trang của khu, ảnh không lazy thì React cho tải trước ảnh ở mọi lượt mở trang.
          // eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh trong public, không qua image optimizer (AGENTS.md, mục Giao diện)
          <img src={`/site/mascot-${mascot.name}.webp`} alt="" loading="lazy" width={mascot.width} height={mascot.height} className="h-32 w-auto sm:h-40" />
        )}
        {/* `data-error-title`: trong khung game, `.game-sheet h1` bị ẩn; tiêu đề lỗi thì phải thấy (globals.css). */}
        <h1 data-error-title="" className={`${style.title} text-balance`}>
          {title}
        </h1>
        <p role={kind === 'notFound' || kind === 'noCenter' ? undefined : 'alert'} className={`${style.body} text-pretty`}>
          {body}
        </p>
        <div className="mt-2 flex w-full flex-col items-stretch gap-3 sm:w-auto sm:min-w-56">
          <Action action={action} className={style.primary} />
          {secondary ? <Action action={secondary} className={style.secondary} /> : null}
        </div>
        {code ? <p className={`text-xs break-all ${style.code}`}>{code}</p> : null}
      </div>
    </Frame>
  );
}
