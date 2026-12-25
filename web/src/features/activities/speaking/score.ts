/**
 * Mức điểm phát âm chỉ để TÔ MÀU hiển thị (xanh, vàng, đỏ): không phải số nghiệp vụ. Ngưỡng tính điểm cho nhiệm vụ luyện nói là
 * `daily_quests.threshold_pct` ở api, app không tự quyết.
 */
export type Band = 'good' | 'fair' | 'poor';

const GOOD_FROM = 80;
const FAIR_FROM = 60;

/** Từ em đọc sót (`OMISSION`): gạch ngang, không hiện điểm 0. */
export function isMissed(word: { errorType?: string }): boolean {
  return word.errorType === 'OMISSION';
}

/** Mức của một từ: từ có âm sai chắc chắn (`MISPRONUNCIATION`) không bao giờ là xanh, dù điểm cả từ còn cao. */
export function wordBand(word: { score?: number; errorType?: string }): Band {
  const band = bandOf(word.score ?? 0);
  return band === 'good' && word.errorType === 'MISPRONUNCIATION' ? 'fair' : band;
}

export function bandOf(score: number): Band {
  if (score >= GOOD_FROM) return 'good';
  return score >= FAIR_FROM ? 'fair' : 'poor';
}
