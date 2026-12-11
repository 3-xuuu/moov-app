'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { BTN_NAVY, CARD, FOCUS } from '../hub/styles';
import { ProfilePicker } from './ProfilePicker';
import { useFamilyProfiles } from './family';

/**
 * "Đổi bạn khác" ở menu Em: chỉ hiện khi máy này có phiên gia đình với từ hai hồ sơ trở lên. Đổi xong thì xoá cache và nạp lại trang: mọi dữ liệu trên màn là của hồ sơ cũ.
 * Máy riêng của con (đã rời gia đình, hay chưa từng đăng nhập bằng email phụ huynh) không có phiên gia đình nên không thấy nút này.
 */
export function SwitchProfile() {
  const t = useTranslations('student.family');
  const queryClient = useQueryClient();
  const profiles = useFamilyProfiles();
  const [open, setOpen] = useState(false);
  if (!profiles.data || profiles.data.profiles.length < 2) return null;

  return (
    <section aria-labelledby="me-family" className={`p-4 ${CARD}`}>
      <h2 id="me-family" className="font-display text-base font-semibold">
        {t('switchTitle')}
      </h2>
      {open ? (
        <div className="mt-3">
          <ProfilePicker
            profiles={profiles.data.profiles}
            pinRequired={profiles.data.pinRequired}
            onPicked={() => {
              queryClient.clear();
              window.location.reload();
            }}
          />
          <button type="button" onClick={() => setOpen(false)} className={`mt-3 min-h-11 text-sm font-semibold text-site-navy underline ${FOCUS}`}>
            {t('cancel')}
          </button>
        </div>
      ) : (
        <button type="button" onClick={() => setOpen(true)} className={`${BTN_NAVY} mt-3`}>
          {t('switchButton')}
        </button>
      )}
    </section>
  );
}
