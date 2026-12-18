'use client';

import { useTranslations } from 'next-intl';
import { AvatarPicker } from './AvatarPicker';
import { useStudentProgress } from './queries';
import { CARD } from './styles';

/** Lời mời chọn avatar ở trang chủ lúc em mới vào (chưa chọn avatar nào). Chọn xong thì thẻ tự biến mất; đổi lại ở Hồ sơ của em. Miễn phí, không cần cấp độ. */
export function AvatarPrompt() {
  const t = useTranslations('student.avatar');
  const progress = useStudentProgress();
  if (!progress.data || progress.data.avatar) return null;
  return (
    <section aria-label={t('label')} className={`mb-6 flex flex-col gap-3 p-5 ${CARD}`}>
      <p className="text-[15px] text-site-text-2">{t('intro')}</p>
      <AvatarPicker current={progress.data.avatar} />
    </section>
  );
}
