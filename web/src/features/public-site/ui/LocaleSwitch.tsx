import { LanguageMenu } from '@/shared/ui/LanguageMenu';
import { GlobeIcon } from './icons';

/** Đổi ngôn ngữ ở trang công khai: nút quả địa cầu kèm ngôn ngữ đang dùng (`.lang1` của V0-08), mở danh sách sáu ngôn ngữ. */
export function LocaleSwitch({ label }: { label: string }) {
  return (
    <LanguageMenu
      label={label}
      icon={<GlobeIcon />}
      buttonClass="flex h-11 touch-manipulation items-center gap-1.5 rounded-[10px] border border-site-line px-2.5 font-display text-[13px] font-bold text-site-text-2 hover:bg-site-paper-2 group-data-[top=true]/header:border-white/40 group-data-[top=true]/header:text-white group-data-[top=true]/header:hover:bg-white/10 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-site-navy"
      panelClass="right-0 border-site-line bg-white font-body text-site-text"
      itemClass="hover:bg-site-paper-2 aria-[current=true]:bg-site-paper-2 aria-[current=true]:text-site-navy focus-visible:outline-site-navy"
    />
  );
}
