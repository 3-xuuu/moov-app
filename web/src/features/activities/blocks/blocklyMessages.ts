import * as Blockly from 'blockly/core';
import * as en from 'blockly/msg/en';
import { isLocale, type Locale } from '@/i18n/config';

/** Gói chữ của Blockly cho mỗi ngôn ngữ giao diện; `import()` để máy chỉ tải gói của ngôn ngữ đang dùng. Tiếng Anh nhập tĩnh: là bản dự phòng, không được hỏng theo mạng. */
const PACKS: Record<Locale, () => Promise<object>> = {
  vi: () => import('blockly/msg/vi'),
  en: () => Promise.resolve(en),
  zh: () => import('blockly/msg/zh-hans'),
  fr: () => import('blockly/msg/fr'),
  es: () => import('blockly/msg/es'),
  id: () => import('blockly/msg/id'),
};

/**
 * Tải gói chữ rồi trả hàm đặt nó vào Blockly. `Blockly.Msg` là biến chung, nên gọi hàm ngay trước khi đăng ký khối và dựng workspace. Tải hỏng (mất mạng) thì dùng tiếng Anh.
 */
export async function loadBlocklyMessages(locale: string): Promise<() => void> {
  const pack = await PACKS[isLocale(locale) ? locale : 'en']().catch(() => en);
  return () => Blockly.setLocale(pack as Record<string, string>);
}
