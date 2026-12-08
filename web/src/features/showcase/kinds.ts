/** Loại tác phẩm trên phòng trưng bày (khớp `showcase_items.kind` ở api). */
export const SHOWCASE_KINDS = ['STAGE', 'APP', 'JR'] as const;
export type ShowcaseKind = (typeof SHOWCASE_KINDS)[number];

/** Năm cảm xúc có sẵn (khoá khớp api); không có ô chữ tự do. */
export const REACTIONS = [
  { key: 'LIKE', glyph: '👍' },
  { key: 'LOVE', glyph: '❤️' },
  { key: 'WOW', glyph: '😮' },
  { key: 'CLAP', glyph: '👏' },
  { key: 'STAR', glyph: '⭐' },
] as const;
export type ReactionKey = (typeof REACTIONS)[number]['key'];

/** Lý do báo cáo (khoá khớp api). */
export const REPORT_REASONS = ['UNKIND', 'CONTACT', 'COPY', 'OTHER'] as const;
export type ReportReason = (typeof REPORT_REASONS)[number];

export function isKind(value: string | undefined): value is ShowcaseKind {
  return value === 'STAGE' || value === 'APP' || value === 'JR';
}

export function isReaction(value: string | undefined): value is ReactionKey {
  return REACTIONS.some((reaction) => reaction.key === value);
}
