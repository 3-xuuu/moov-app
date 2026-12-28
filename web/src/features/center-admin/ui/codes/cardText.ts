import type { Locale } from '@/i18n/config';

/**
 * Chữ cố định trên thẻ in, theo NGÔN NGỮ CỦA THẺ (không theo giao diện): bản sao của `CodeExportWriter` ở api cho bản xem trước, đổi một nơi thì đổi cả hai.
 * Không nằm trong `messages/` vì mỗi ngôn ngữ giao diện đều cần đủ sáu khối.
 */
type CardText = {
  code: string;
  validMonths: (months: number) => string;
  validUntil: (date: string) => string;
  instruction: string;
  link: string;
  footer: (at: { page: number; pages: number; number: string; date: string }) => string;
};

export const CARD_TEXT: Record<Locale, CardText> = {
  vi: {
    code: 'Mã kích hoạt',
    validMonths: (n) => `Hạn dùng ${n} tháng kể từ khi kích hoạt.`,
    validUntil: (date) => `Dùng được đến hết ngày ${date}.`,
    instruction: 'Quét QR · đăng nhập · bấm Kích hoạt',
    link: 'Quét mã QR hoặc nhập mã tại',
    footer: ({ page, pages, number, date }) => `Trang ${page}/${pages} · Lô ${number} · in ${date} · moovpark.com`,
  },
  en: {
    code: 'Activation code',
    validMonths: (n) => `Valid for ${n} ${n === 1 ? 'month' : 'months'} from activation.`,
    validUntil: (date) => `Valid until the end of ${date}.`,
    instruction: 'Scan QR · sign in · tap Activate',
    link: 'Scan the QR code or enter the code at',
    footer: ({ page, pages, number, date }) => `Page ${page}/${pages} · Batch ${number} · printed ${date} · moovpark.com`,
  },
  zh: {
    code: '激活码',
    validMonths: (n) => `自激活起 ${n} 个月内有效。`,
    validUntil: (date) => `有效期至 ${date}（含当日）。`,
    instruction: '扫描二维码 · 登录 · 点击“激活”',
    link: '扫描二维码，或在此输入激活码：',
    footer: ({ page, pages, number, date }) => `第 ${page}/${pages} 页 · 批次 ${number} · 打印日期 ${date} · moovpark.com`,
  },
  fr: {
    code: 'Code d’activation',
    validMonths: (n) => `Valable ${n} mois à partir de l’activation.`,
    validUntil: (date) => `Valable jusqu’au ${date} inclus.`,
    instruction: 'Scanner le QR · se connecter · Activer',
    link: 'Scannez le QR code ou saisissez le code sur',
    footer: ({ page, pages, number, date }) => `Page ${page}/${pages} · Lot ${number} · imprimé le ${date} · moovpark.com`,
  },
  es: {
    code: 'Código de activación',
    validMonths: (n) => `Válido ${n} ${n === 1 ? 'mes' : 'meses'} desde la activación.`,
    validUntil: (date) => `Válido hasta el ${date} inclusive.`,
    instruction: 'Escanea el QR · inicia sesión · Activar',
    link: 'Escanea el código QR o introduce el código en',
    footer: ({ page, pages, number, date }) => `Página ${page}/${pages} · Lote ${number} · impreso el ${date} · moovpark.com`,
  },
  id: {
    code: 'Kode aktivasi',
    validMonths: (n) => `Berlaku ${n} bulan sejak diaktifkan.`,
    validUntil: (date) => `Berlaku sampai akhir ${date}.`,
    instruction: 'Pindai QR · masuk · ketuk Aktifkan',
    link: 'Pindai kode QR atau masukkan kode di',
    footer: ({ page, pages, number, date }) => `Halaman ${page}/${pages} · Batch ${number} · dicetak ${date} · moovpark.com`,
  },
};
