/**
 * Mức điểm phát âm chỉ để TÔ MÀU hiển thị (xanh, vàng, đỏ): không phải số nghiệp vụ. Ngưỡng tính điểm cho nhiệm vụ luyện nói là
 * `daily_quests.threshold_pct` ở api, app không tự quyết.
 */
export type Band = 'good' | 'fair' | 'poor';

const GOOD_FROM = 80;
const FAIR_FROM = 60;

export function bandOf(score: number): Band {
  if (score >= GOOD_FROM) return 'good';
  return score >= FAIR_FROM ? 'fair' : 'poor';
}
