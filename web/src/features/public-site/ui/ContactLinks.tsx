import { getTranslations } from 'next-intl/server';
import { CONTACT, SOCIAL } from '../contact';
import { FacebookIcon, InstagramIcon, MailIcon, YoutubeIcon, ZaloIcon } from './icons';
import { BTN_ORANGE, BTN_OUTLINE_LIGHT, FOCUS, FOCUS_LIGHT } from './styles';

const ICONS = { zalo: ZaloIcon, facebook: FacebookIcon, instagram: InstagramIcon, youtube: YoutubeIcon } as const;

/** Link ra trang ngoài: mở thẻ mới, không gửi `window.opener` và referrer sang mạng xã hội. */
const EXTERNAL = { target: '_blank', rel: 'noopener noreferrer' } as const;

/** Email và bốn mạng xã hội ở chân trang: nút tròn 44px (vùng bấm tối thiểu, AGENTS.md mục Giao diện). */
export async function FooterContact() {
  const t = await getTranslations('site.contact');

  return (
    <div className="flex flex-wrap items-center gap-x-5 gap-y-3">
      <a href={`mailto:${CONTACT.email}`} className={`inline-flex min-h-11 items-center gap-2 rounded text-sm font-semibold text-site-text-2 underline-offset-4 hover:text-site-navy hover:underline ${FOCUS}`}>
        <MailIcon size={18} />
        {CONTACT.email}
      </a>
      <ul aria-label={t('socialLabel')} className="flex gap-2">
        {SOCIAL.map((item) => {
          const Icon = ICONS[item.key];
          return (
            <li key={item.key}>
              <a
                href={item.href}
                {...EXTERNAL}
                aria-label={t('socialLink', { name: item.label })}
                className={`grid size-11 place-items-center rounded-full bg-white text-site-text-2 transition-[color,background-color,transform] duration-150 hover:-translate-y-0.5 hover:bg-site-night hover:text-white ${FOCUS}`}
              >
                <Icon size={20} />
              </a>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

/** Hai nút liên hệ trên nền navy: Zalo (kênh trả lời nhanh nhất) và email. */
export async function ContactButtons() {
  const t = await getTranslations('site.contact');

  return (
    <div className="flex flex-col gap-3 sm:flex-row sm:gap-3.5">
      <a href={CONTACT.zalo} {...EXTERNAL} className={`${BTN_ORANGE} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
        <ZaloIcon size={20} />
        {t('zalo')}
      </a>
      <a href={`mailto:${CONTACT.email}`} className={`${BTN_OUTLINE_LIGHT} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
        <MailIcon size={20} />
        {t('email')}
      </a>
    </div>
  );
}
