import { fromAcceptLanguage, isLocale, type Locale } from '@/i18n/config';

/**
 * Chữ của màn lỗi ở những chỗ KHÔNG dùng được next-intl: `app/global-error.tsx` (layout gốc đã hỏng) và trang HTML tĩnh của `proxy.ts`.
 * Chép đúng từ `errorScreen.*` và `common.retry` của `messages/<lang>.json`; `e2e/error-pages.spec.ts` đỏ khi hai bên lệch nhau.
 */
export type ErrorTexts = {
  noCenter: { title: string; body: string };
  updating: { title: string; body: string };
  error: { title: string; body: string };
  offline: { title: string; body: string };
  home: string;
  reload: string;
  retry: string;
  findCenter: string;
  /** `{code}` được thay bằng mã. */
  code: string;
};

export const ERROR_TEXTS: Record<Locale, ErrorTexts> = {
  vi: {
    noCenter: { title: 'Không có trung tâm ở địa chỉ này', body: 'Kiểm tra lại địa chỉ, hoặc bấm Tìm trung tâm để mở đúng trang.' },
    updating: { title: 'Hệ thống đang cập nhật', body: 'Việc này thường chỉ mất ít phút. Bấm Tải lại để mở lại trang.' },
    error: { title: 'Trang này đang gặp lỗi', body: 'Bấm Thử lại. Nếu vẫn chưa được, đợi vài phút rồi mở lại trang.' },
    offline: { title: 'Máy đang mất mạng', body: 'Kiểm tra Wi-Fi hoặc dữ liệu di động, rồi bấm Thử lại.' },
    home: 'Về trang chủ',
    reload: 'Tải lại',
    retry: 'Thử lại',
    findCenter: 'Tìm trung tâm',
    code: 'Mã lỗi: {code}',
  },
  en: {
    noCenter: { title: 'There is no center at this address', body: 'Check the address, or use Find a center to open the right page.' },
    updating: { title: 'The system is being updated', body: 'This usually takes only a few minutes. Press Reload to open the page again.' },
    error: { title: 'This page has a problem', body: 'Press Try again. If it still does not work, wait a few minutes and open the page again.' },
    offline: { title: 'You are offline', body: 'Check your Wi-Fi or mobile data, then press Try again.' },
    home: 'Go to the home page',
    reload: 'Reload',
    retry: 'Try again',
    findCenter: 'Find a center',
    code: 'Error code: {code}',
  },
  zh: {
    noCenter: { title: '该网址下没有机构', body: '请检查网址，或点“查找机构”打开正确的页面。' },
    updating: { title: '系统正在更新', body: '通常只需几分钟。请点“重新加载”再次打开页面。' },
    error: { title: '这个页面出了问题', body: '请点“再试一次”。如果还是不行，请等几分钟后重新打开页面。' },
    offline: { title: '网络已断开', body: '请检查 Wi-Fi 或移动数据，然后点“再试一次”。' },
    home: '回到首页',
    reload: '重新加载',
    retry: '再试一次',
    findCenter: '查找机构',
    code: '错误代码：{code}',
  },
  fr: {
    noCenter: { title: 'Aucun centre à cette adresse', body: 'Vérifiez l’adresse, ou utilisez « Trouver un centre » pour ouvrir la bonne page.' },
    updating: { title: 'Mise à jour en cours', body: 'Cela ne prend généralement que quelques minutes. Appuyez sur « Recharger » pour rouvrir la page.' },
    error: { title: 'Cette page rencontre un problème', body: 'Appuyez sur « Réessayer ». Si cela ne marche toujours pas, attendez quelques minutes puis rouvrez la page.' },
    offline: { title: 'Vous êtes hors ligne', body: 'Vérifiez le Wi-Fi ou les données mobiles, puis appuyez sur « Réessayer ».' },
    home: 'Retour à l’accueil',
    reload: 'Recharger',
    retry: 'Réessayer',
    findCenter: 'Trouver un centre',
    code: 'Code d’erreur : {code}',
  },
  es: {
    noCenter: { title: 'No hay ningún centro en esta dirección', body: 'Revise la dirección o use «Buscar un centro» para abrir la página correcta.' },
    updating: { title: 'El sistema se está actualizando', body: 'Normalmente tarda solo unos minutos. Pulse «Recargar» para abrir la página otra vez.' },
    error: { title: 'Esta página tiene un problema', body: 'Pulse «Volver a intentar». Si sigue sin funcionar, espere unos minutos y abra la página otra vez.' },
    offline: { title: 'No hay conexión a internet', body: 'Revise el Wi-Fi o los datos móviles y pulse «Volver a intentar».' },
    home: 'Volver al inicio',
    reload: 'Recargar',
    retry: 'Volver a intentar',
    findCenter: 'Buscar un centro',
    code: 'Código de error: {code}',
  },
  id: {
    noCenter: { title: 'Tidak ada lembaga di alamat ini', body: 'Periksa alamatnya, atau pakai “Cari lembaga” untuk membuka halaman yang benar.' },
    updating: { title: 'Sistem sedang diperbarui', body: 'Biasanya hanya beberapa menit. Tekan “Muat ulang” untuk membuka halaman lagi.' },
    error: { title: 'Halaman ini sedang bermasalah', body: 'Tekan “Coba lagi”. Jika masih belum bisa, tunggu beberapa menit lalu buka lagi halamannya.' },
    offline: { title: 'Perangkat sedang tidak tersambung internet', body: 'Periksa Wi-Fi atau data seluler, lalu tekan “Coba lagi”.' },
    home: 'Ke beranda',
    reload: 'Muat ulang',
    retry: 'Coba lagi',
    findCenter: 'Cari lembaga',
    code: 'Kode galat: {code}',
  },
};

/** Ngôn ngữ đầu tiên app có trong một `Accept-Language` (hay `navigator.languages` nối bằng dấu phẩy); không có thì tiếng Anh. */
export function errorLocale(acceptLanguage: string | null | undefined, cookie?: string): Locale {
  if (isLocale(cookie)) return cookie;
  return fromAcceptLanguage(acceptLanguage ?? '') ?? 'en';
}
