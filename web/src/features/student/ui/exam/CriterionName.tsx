'use client';

import { useTranslations } from 'next-intl';

const CODES = [
  'TASK_ACHIEVEMENT',
  'TASK_RESPONSE',
  'COHERENCE_COHESION',
  'LEXICAL_RESOURCE',
  'GRAMMAR',
  'CONTENT',
  'COMMUNICATIVE_ACHIEVEMENT',
  'ORGANISATION',
  'LANGUAGE',
  'HOLISTIC',
  'COMPREHENSIBLE',
  'ACCURACY',
] as const;

/** Tên tiêu chí chấm viết: tên dùng trong kỳ thi kèm một câu dễ hiểu. Mã lạ (api thêm mã mới) hiện nguyên mã. */
export function CriterionName({ codes }: { codes: string[] }) {
  const t = useTranslations('student.writingRoom.criteria');
  const known = codes.map((code) => CODES.find((entry) => entry === code) ?? code);
  const names = known.map((code) => CODES.find((entry) => entry === code));
  return (
    <span className="min-w-0">
      <span className="font-display font-bold text-site-ink">{known.map((code, index) => (names[index] ? t(`${names[index]}.name`) : code)).join(' / ')}</span>
      <span className="block text-[13px] text-site-muted">{names.flatMap((name) => (name ? [t(`${name}.hint`)] : [])).join(' / ')}</span>
    </span>
  );
}
