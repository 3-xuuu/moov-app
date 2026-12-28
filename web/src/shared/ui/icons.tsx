import type { SVGProps } from 'react';

/** Icon nét 16px, 1.5px, một bộ cho cả app. Trang trí: tên đi kèm luôn là chữ bên cạnh, nên ẩn với trình đọc màn hình. */
function Icon(props: SVGProps<SVGSVGElement>) {
  return (
    <svg width={16} height={16} viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth={1.5} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false" {...props} />
  );
}

export const BellIcon = () => (
  <Icon>
    <path d="M3.5 11.5V7a4.5 4.5 0 0 1 9 0v4.5M2.5 11.5h11M6.5 13.5h3" />
  </Icon>
);

export const HomeIcon = () => (
  <Icon>
    <path d="M2.5 7 8 2.5 13.5 7v6a.5.5 0 0 1-.5.5H9.5V10h-3v3.5H3a.5.5 0 0 1-.5-.5V7Z" />
  </Icon>
);

export const UsersIcon = () => (
  <Icon>
    <circle cx="6" cy="5.5" r="2.5" />
    <path d="M1.5 13.5c.5-2.3 2.3-3.5 4.5-3.5s4 1.2 4.5 3.5" />
    <path d="M10.5 3.2a2.5 2.5 0 0 1 0 4.6M12 10.3c1.3.5 2.2 1.6 2.5 3.2" />
  </Icon>
);

export const BrushIcon = () => (
  <Icon>
    <path d="M13.5 2.5 7 9" />
    <path d="M6.5 8.5c-1.7 0-3 1.3-3 3 0 .8-.5 1.5-1 2 2.5.5 5-.6 5-3 0-.7-.4-1.3-1-2Z" />
  </Icon>
);

export const SettingsIcon = () => (
  <Icon>
    <path d="M2.5 4.5h5M10.5 4.5h3M2.5 11.5h2M7.5 11.5h6" />
    <circle cx="9" cy="4.5" r="1.5" />
    <circle cx="6" cy="11.5" r="1.5" />
  </Icon>
);

export const ListIcon = () => (
  <Icon>
    <path d="M5.5 4h8M5.5 8h8M5.5 12h8" />
    <path d="M2.5 4h.01M2.5 8h.01M2.5 12h.01" />
  </Icon>
);

export const MenuIcon = () => (
  <Icon>
    <path d="M2.5 4h11M2.5 8h11M2.5 12h11" />
  </Icon>
);

export const CloseIcon = () => (
  <Icon>
    <path d="M3.5 3.5l9 9M12.5 3.5l-9 9" />
  </Icon>
);

export const SignOutIcon = () => (
  <Icon>
    <path d="M6 2.5H3a.5.5 0 0 0-.5.5v10a.5.5 0 0 0 .5.5h3M10.5 11 13.5 8l-3-3M13.5 8H6" />
  </Icon>
);

export const BookIcon = () => (
  <Icon>
    <path d="M2.5 3.5c1.8-.6 3.7-.6 5.5.5v9c-1.8-1.1-3.7-1.1-5.5-.5v-9Z" />
    <path d="M13.5 3.5c-1.8-.6-3.7-.6-5.5.5v9c1.8-1.1 3.7-1.1 5.5-.5v-9Z" />
  </Icon>
);

export const TicketIcon = () => (
  <Icon>
    <path d="M2.5 5.5a1 1 0 0 1 1-1h9a1 1 0 0 1 1 1v1.2a1.3 1.3 0 0 0 0 2.6v1.2a1 1 0 0 1-1 1h-9a1 1 0 0 1-1-1V9.3a1.3 1.3 0 0 0 0-2.6V5.5Z" />
    <path d="M9.5 4.5v7" strokeDasharray="1.5 1.5" />
  </Icon>
);

export const GlobeIcon = () => (
  <Icon>
    <circle cx="8" cy="8" r="6" />
    <path d="M2 8h12M8 2c1.8 1.7 2.7 3.7 2.7 6S9.8 12.3 8 14M8 2C6.2 3.7 5.3 5.7 5.3 8S6.2 12.3 8 14" />
  </Icon>
);

export const ImageIcon = () => (
  <Icon>
    <rect x="2.5" y="3" width="11" height="10" rx="1" />
    <circle cx="6" cy="6.5" r="1" />
    <path d="m2.5 11.5 3.5-3 2.5 2 2-1.5 3 2.5" />
  </Icon>
);

export const CheckIcon = () => (
  <Icon>
    <path d="M3 8.5 6.5 12 13 4.5" />
  </Icon>
);

export const ArrowUpIcon = () => (
  <Icon>
    <path d="M8 13V3M3.5 7.5 8 3l4.5 4.5" />
  </Icon>
);

export const ArrowDownIcon = () => (
  <Icon>
    <path d="M8 3v10M3.5 8.5 8 13l4.5-4.5" />
  </Icon>
);

export const WalletIcon = () => (
  <Icon>
    <path d="M12.5 5V3.5a1 1 0 0 0-1-1H3.5a1.5 1.5 0 0 0 0 3h9a1 1 0 0 1 1 1V9" />
    <path d="M2 4v8a1.5 1.5 0 0 0 1.5 1.5h9a1 1 0 0 0 1-1V11" />
    <path d="M14 9v2h-2.5a1 1 0 0 1 0-2H14Z" />
  </Icon>
);

export const ChevronDownIcon = () => (
  <Icon>
    <path d="m4 6 4 4 4-4" />
  </Icon>
);

export const LibraryIcon = () => (
  <Icon>
    <path d="M3 2.5v11M6 2.5v11" />
    <path d="m9 3 3.5 10" />
  </Icon>
);

export const StudentIcon = () => (
  <Icon>
    <path d="M1.5 6 8 3l6.5 3L8 9 1.5 6Z" />
    <path d="M4 7.3V10c0 1 1.8 2 4 2s4-1 4-2V7.3" />
    <path d="M14.5 6v3.5" />
  </Icon>
);

export const UserIcon = () => (
  <Icon>
    <circle cx="8" cy="5.5" r="2.75" />
    <path d="M2.75 14c.6-2.6 2.6-4 5.25-4s4.65 1.4 5.25 4" />
  </Icon>
);

export const LockIcon = () => (
  <Icon>
    <rect x="3" y="7" width="10" height="6.5" rx="1.5" />
    <path d="M5.5 7V5a2.5 2.5 0 0 1 5 0v2" />
  </Icon>
);

export const PlusIcon = () => (
  <Icon>
    <path d="M8 3v10M3 8h10" />
  </Icon>
);

export const ArrowLeftIcon = () => (
  <Icon>
    <path d="M13 8H3M7 4 3 8l4 4" />
  </Icon>
);

export const ArrowRightIcon = () => (
  <Icon>
    <path d="M3 8h10M9 4l4 4-4 4" />
  </Icon>
);

export const PrinterIcon = () => (
  <Icon>
    <path d="M4 6V2h8v4M4 12H2.5V7h11v5H12M4 9h8v5H4z" />
  </Icon>
);

export const MailIcon = () => (
  <Icon>
    <path d="M2 4h12v8H2zM2 4l6 5 6-5" />
  </Icon>
);

export const DownloadIcon = () => (
  <Icon>
    <path d="M8 2v8M5 7l3 3 3-3M3 13h10" />
  </Icon>
);

export const ShieldIcon = () => (
  <Icon>
    <path d="M8 2l5 2v4c0 3-2 5-5 6-3-1-5-3-5-6V4z" />
  </Icon>
);

export const AlertIcon = () => (
  <Icon>
    <path d="M8 2l6.5 11h-13zM8 6.5v3M8 11.5v.01" />
  </Icon>
);

export const CopyIcon = () => (
  <Icon>
    <path d="M5.5 5.5h7v8h-7zM3.5 10.5v-8h7" />
  </Icon>
);

export const ChartIcon = () => (
  <Icon>
    <path d="M2.5 2.5v11h11" />
    <path d="M5.5 10.5V8M8.5 10.5V5.5M11.5 10.5V7" />
  </Icon>
);

export const ReceiptIcon = () => (
  <Icon>
    <path d="M3.5 1.5h9v13l-1.5-1-1.5 1-1.5-1-1.5 1-1.5-1-1.5 1v-13Z" />
    <path d="M6 5h4M6 8h4M6 11h2" />
  </Icon>
);

export const RefreshIcon = () => (
  <Icon>
    <path d="M13.5 8a5.5 5.5 0 1 1-1.6-3.9" />
    <path d="M13.5 2.5v3h-3" />
  </Icon>
);

export const ChevronRightIcon = () => (
  <Icon>
    <path d="m6 3.5 4.5 4.5L6 12.5" />
  </Icon>
);

export const UploadIcon = () => (
  <Icon>
    <path d="M8 10V2M5 5l3-3 3 3M3 13h10" />
  </Icon>
);

export const SearchIcon = () => (
  <Icon>
    <circle cx="7" cy="7" r="4.5" />
    <path d="m10.5 10.5 3 3" />
  </Icon>
);

export const MusicIcon = ({ size = 16 }: { size?: number }) => (
  <Icon width={size} height={size}>
    <path d="M6 12.5V3.5l7-1.5v9" />
    <circle cx="4.5" cy="12.5" r="1.75" />
    <circle cx="11.5" cy="11" r="1.75" />
  </Icon>
);

export const SaveIcon = () => (
  <Icon>
    <path d="M3 2.5h8l2 2v9H3v-11Z" />
    <path d="M5.5 2.5v3.5h4V2.5M5.5 13.5V9.5h5v4" />
  </Icon>
);

export const UserPlusIcon = () => (
  <Icon>
    <circle cx="6" cy="5.5" r="2.5" />
    <path d="M1.5 13.5c.5-2.3 2.3-3.5 4.5-3.5s4 1.2 4.5 3.5M12.5 5v4M10.5 7h4" />
  </Icon>
);

export const MicIcon = () => (
  <Icon>
    <rect x="6" y="1.5" width="4" height="8" rx="2" />
    <path d="M3.5 7.5a4.5 4.5 0 0 0 9 0M8 12v2.5" />
  </Icon>
);

export const PlanetIcon = () => (
  <Icon>
    <circle cx="8" cy="8" r="3.5" />
    <path d="M2 11.5c-.6-1.2 2.5-4.4 6.8-6.6 3.4-1.7 5.7-2 6.2-.9.5 1.1-1.6 3.4-5.2 5.5" />
  </Icon>
);

export const SwordsIcon = () => (
  <Icon>
    <path d="M3 3l7 7M3 3v3.5M3 3h3.5M13 3l-7 7M13 3v3.5M13 3H9.5M5 11l-2 2M6.5 12.5 5 11M11 11l2 2M9.5 12.5 11 11" />
  </Icon>
);

/** Dấu ngoặc nhọn của mã nguồn: loại bài lập trình bằng chữ (CODE_TEXT). */
export const CodeIcon = () => (
  <Icon>
    <path d="M5.5 4 2 8l3.5 4M10.5 4 14 8l-3.5 4M9 3 7 13" />
  </Icon>
);

/** Điện thoại: loại bài Xưởng App (APP_BUILDER). */
export const PhoneIcon = () => (
  <Icon>
    <rect x="4.5" y="1.5" width="7" height="13" rx="1.5" />
    <path d="M7 12.5h2" />
  </Icon>
);

/** Sân khấu có rèm hai bên: loại bài Sân khấu Khối (BLOCK_STAGE). */
export const StageIcon = () => (
  <Icon>
    <path d="M1.5 2.5h13M2.5 2.5v9l3-2.5V2.5M13.5 2.5v9l-3-2.5V2.5M1.5 13.5h13" />
  </Icon>
);

/** Sân khấu Bé (BLOCK_JR): khối ghép kiểu xếp hình có cờ, phân biệt với sân khấu rèm của Sân khấu Khối. */
export const JrStageIcon = () => (
  <Icon>
    <path d="M2.5 13.5V6.5h4l1 1 1-1h5v7h-11zM4.5 6.5V2.5M4.5 2.5l3.5 1.25L4.5 5" />
  </Icon>
);

export const VolumeIcon = () => (
  <Icon>
    <path d="M7.5 3 4.5 5.5H2v5h2.5L7.5 13V3ZM10 5.8a3 3 0 0 1 0 4.4M11.8 3.8a5.5 5.5 0 0 1 0 8.4" />
  </Icon>
);
