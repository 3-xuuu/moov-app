'use client';

import { useTranslations } from 'next-intl';
import { BellIcon } from '../ui/hub/icons';
import { BTN_NAVY, CARD, FOCUS } from '../ui/hub/styles';
import { usePush } from './usePush';

/**
 * Nút "Bật thông báo" (U18), ở menu Em và ở chế độ phụ huynh. Không bao giờ tự hiện hộp xin quyền: hộp chỉ hiện khi bấm "Bật". Không hiện gì khi nền tảng chưa bật web push hay
 * trình duyệt không hỗ trợ. iPhone chưa cài app ra màn hình chính chỉ nhận lời nhắc cài (iOS chỉ cho thông báo đẩy ở app đã cài, từ iOS 16.4).
 */
export function PushCard() {
  const t = useTranslations('student.push');
  const { state, failed, enable, disable } = usePush();
  if (state === 'loading' || state === 'hidden') return null;

  const hint = state === 'ios-install' ? t('iosInstall') : state === 'denied' ? t('denied') : state === 'on' ? t('onHint') : t('offHint');
  return (
    <section aria-label={t('title')} className={`grid gap-3 p-4 ${CARD}`}>
      {/* Chữ chiếm cả bề ngang còn lại; nút nằm DƯỚI chữ (trước đây nằm cùng hàng và ép cột chữ còn vài chữ mỗi dòng trên điện thoại). */}
      <div className="flex items-start gap-3">
        <span className="grid size-11 shrink-0 place-items-center rounded-xl bg-site-cyan-soft text-site-navy">
          <BellIcon size={24} />
        </span>
        <span className="min-w-0 flex-1">
          <span className="block font-display text-base font-bold text-site-ink">{t('title')}</span>
          <span className="block text-sm text-site-muted">{hint}</span>
          {failed ? (
            <span role="alert" className="mt-1 block text-sm text-site-red-ink">
              {t('failed')}
            </span>
          ) : null}
        </span>
      </div>
      {state === 'off' || state === 'busy' ? (
        <button type="button" disabled={state === 'busy'} onClick={enable} className={`${BTN_NAVY} h-11 w-full rounded-xl px-4 text-[15px] disabled:opacity-60 sm:w-auto sm:justify-self-start ${FOCUS}`}>
          {t('enable')}
        </button>
      ) : null}
      {state === 'on' ? (
        <button type="button" onClick={disable} className={`h-11 w-full touch-manipulation rounded-xl border-2 border-site-lift bg-white px-4 font-display text-[15px] font-bold text-site-ink sm:w-auto sm:justify-self-start ${FOCUS}`}>
          {t('disable')}
        </button>
      ) : null}
    </section>
  );
}
