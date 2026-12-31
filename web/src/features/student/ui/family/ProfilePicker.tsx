'use client';

import { useTranslations } from 'next-intl';
import { useState, type FormEvent } from 'react';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { isApiError } from '@/shared/api/http';
import { BTN_NAVY, CARD, FOCUS, KID_INPUT } from '../hub/styles';
import type { StudentSession } from '../useStudentMe';
import { avatarEmoji } from './avatars';
import { useSelectProfile, type Profile } from './family';

/**
 * Chọn hồ sơ con của gia đình (Nhóm 12, lát F): sau OTP của phụ huynh (nhiều con) hoặc khi đổi con ở menu Em. Trong vài phút sau OTP chọn thẳng; sau đó api đòi PIN phụ huynh
 * của cả nhà (403 `PIN_REQUIRED`): màn hiện ô PIN rồi gửi lại. Con không có PIN thì không tự đổi sang hồ sơ của anh chị em được.
 */
export function ProfilePicker({ profiles, pinRequired = false, onPicked }: { profiles: Profile[]; pinRequired?: boolean; onPicked: (session: StudentSession) => void }) {
  const t = useTranslations('student.family');
  const select = useSelectProfile();
  const [chosen, setChosen] = useState<Profile | null>(null);
  const [pin, setPin] = useState('');
  // Ô PIN hiện từ lần api đòi PIN đầu tiên và ở lại qua các lần nhập sai (lỗi đổi thành PIN_INVALID); chỉ chọn hồ sơ khác mới về trạng thái đầu.
  const [pinMode, setPinMode] = useState(false);
  const onError = (error: unknown) => {
    if (isApiError(error, 'PIN_REQUIRED')) setPinMode(true);
  };
  // null: đã rời màn chọn, request bị bỏ.
  const onSuccess = (session: StudentSession | null) => {
    if (session) onPicked(session);
  };
  const needPin = pinRequired || pinMode;

  function pick(profile: Profile) {
    setChosen(profile);
    setPin('');
    setPinMode(false);
    select.reset();
    // Còn trong cửa sổ sau OTP: chọn thẳng, không hỏi PIN.
    if (!pinRequired) select.mutate({ id: profile.id }, { onSuccess, onError });
  }

  function submitPin(event: FormEvent) {
    event.preventDefault();
    if (chosen) select.mutate({ id: chosen.id, pin }, { onSuccess, onError });
  }

  const pinInvalid = select.isError && isApiError(select.error, 'PIN_INVALID');
  return (
    <div className="flex flex-col gap-4">
      <div className="text-center">
        <h1 className="font-display text-[28px] leading-tight font-bold">{t('pickTitle')}</h1>
        <p className="mt-1 text-base text-site-text-2">{t('pickLead')}</p>
      </div>
      <ul className="grid grid-cols-2 gap-3 sm:grid-cols-3">
        {profiles.map((profile, index) => (
          <li key={profile.id}>
            <button
              type="button"
              aria-pressed={chosen?.id === profile.id}
              disabled={select.isPending}
              onClick={() => pick(profile)}
              className={`flex w-full touch-manipulation flex-col items-center gap-2 p-4 text-center ${CARD} ${FOCUS} ${chosen?.id === profile.id ? 'border-site-cyan' : ''}`}
            >
              <span aria-hidden="true" className="text-5xl leading-none">
                {avatarEmoji(profile.avatar)}
              </span>
              <span className="font-display text-base font-bold break-words">{profile.name ?? t('unnamed', { n: index + 1 })}</span>
            </button>
          </li>
        ))}
      </ul>
      {chosen && needPin ? (
        <form onSubmit={submitPin} className="flex flex-col gap-3">
          <label htmlFor="family-pin" className="font-display text-[15px] font-semibold text-site-text-2">
            {t('pinLabel')}
          </label>
          <input
            id="family-pin"
            type="password"
            inputMode="numeric"
            autoComplete="off"
            pattern="[0-9]{4}"
            maxLength={4}
            required
            autoFocus
            value={pin}
            onChange={(e) => setPin(e.target.value.replace(/\D/g, '').slice(0, 4))}
            aria-invalid={pinInvalid || undefined}
            className={KID_INPUT}
          />
          <button type="submit" disabled={pin.length !== 4 || select.isPending} className={`${BTN_NAVY} w-full disabled:opacity-60`}>
            {t('pinSubmit')}
          </button>
        </form>
      ) : null}
      {select.isError && !(isApiError(select.error, 'PIN_REQUIRED') && !pinInvalid) ? (
        <ErrorNotice error={select.error} message={isApiError(select.error, 'PIN_NOT_SET') ? t('pinNotSet') : undefined} />
      ) : null}
    </div>
  );
}
