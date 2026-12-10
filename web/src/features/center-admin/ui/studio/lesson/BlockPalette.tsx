'use client';

import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { typesForSubject, type ActivityType } from '@/features/activities/editor/model';
import { BlockIcon } from './blockIcons';

/**
 * Bảng "Khối" (Figma V6-03, cột trái): mỗi khối là một loại bài tập. Bấm để thêm một bài tập mới của loại đó vào cuối bài học.
 * Khác Figma: bấm chứ không kéo thả vào canvas (chạm trên điện thoại cũng dùng được), và chỉ có loại bài tập (chữ, ảnh, audio,
 * video là khối nằm TRONG bài tập "Trang nội dung", soạn ở cột phải).
 * Môn của khoá chỉ GỢI Ý: dạng của môn hiện sẵn, các dạng còn lại nằm sau nút "Dạng khác" (soạn tay không bị chặn).
 */
export function BlockPalette({ exam, certExam = false, subject, activeType, disabled, onAdd }: { exam: boolean; certExam?: boolean; subject?: string; activeType: ActivityType | null; disabled: boolean; onAdd: (type: ActivityType) => void }) {
  const t = useTranslations('centerAdmin.lessonEditor');
  const tType = useTranslations('centerAdmin.activityType');
  const { main, other } = typesForSubject(exam, subject, certExam);
  const [showOther, setShowOther] = useState(false);
  const otherOpen = showOther;
  const types = otherOpen ? [...main, ...other] : main;
  return (
    <section aria-labelledby="blocks-title">
      <h2 id="blocks-title" className="text-xs font-semibold tracking-[0.05em] text-muted uppercase">
        {t('blocks')}
      </h2>
      <ul className="mt-2 grid grid-cols-2 gap-2">
        {types.map((type) => (
          <li key={type}>
            <button
              type="button"
              disabled={disabled}
              aria-pressed={activeType === type}
              onClick={() => onAdd(type)}
              className={`flex min-h-11 w-full items-center gap-2 rounded-[var(--radius-control)] border px-2 py-1.5 text-left text-[13px] font-medium hover:bg-raised focus-visible:outline-2 focus-visible:outline-accent disabled:opacity-60 ${
                activeType === type ? 'border-primary bg-raised' : 'border-border bg-surface'
              }`}
            >
              <BlockIcon type={type} />
              <span className="min-w-0 flex-1 leading-tight">{tType(type)}</span>
            </button>
          </li>
        ))}
      </ul>
      {other.length > 0 ? (
        <button
          type="button"
          aria-expanded={otherOpen}
          onClick={() => setShowOther(!otherOpen)}
          className="mt-2 min-h-11 w-full rounded-[var(--radius-control)] px-2 text-left text-[13px] font-medium text-muted hover:bg-raised focus-visible:outline-2 focus-visible:outline-accent"
        >
          {otherOpen ? t('otherTypesHide') : t('otherTypesShow', { count: other.length })}
        </button>
      ) : null}
      <p className="mt-2 text-xs text-muted">{t('blocksHint')}</p>
    </section>
  );
}
