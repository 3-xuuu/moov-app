import type { WorldSlug } from '@/shared/worlds';

/**
 * Hành trình của từng thế giới trên bản đồ khoá học: hình của ô bài, Moov AI mặc đồ của thế giới (đứng cạnh bài đang học
 * và ở các chặng khác) và công trình ở đích. Ảnh đích đến cắt từ ảnh bản đồ của thế giới (`public/site/world-<slug>-goal.webp`).
 * Thêm thế giới thì thêm một dòng ở đây, ảnh đích đến, và tên đích đến ở `student.map.goal.<slug>`.
 */
export type NodeShape = 'circle' | 'bubble' | 'planet' | 'squircle' | 'diamond' | 'hexagon' | 'octagon' | 'shield';

// `mascot`: ảnh Moov AI trong `public/site` (nền trong suốt). Đại dương, sa mạc, băng tuyết chưa có bộ đồ riêng (cướp biển,
// pharaoh, đồ mùa đông): tạm dùng tư thế thường, thay khi có ảnh.
export const JOURNEY: Record<WorldSlug, { shape: NodeShape; mascot: string }> = {
  sky: { shape: 'circle', mascot: 'mascot-rocket' },
  jungle: { shape: 'squircle', mascot: 'outfit-explorer' },
  ocean: { shape: 'bubble', mascot: 'mascot-speak' },
  pyramid: { shape: 'diamond', mascot: 'outfit-explorer' },
  space: { shape: 'planet', mascot: 'outfit-astronaut' },
  robot: { shape: 'hexagon', mascot: 'mascot-hint' },
  ice: { shape: 'octagon', mascot: 'mascot-wave' },
  castle: { shape: 'shield', mascot: 'outfit-knight' },
};

export const mascotImage = (slug: WorldSlug) => `/site/${JOURNEY[slug].mascot}.webp`;
export const goalImage = (slug: WorldSlug) => `/site/world-${slug}-goal.webp`;

/** Class tạo hình của mặt ô. Tailwind cần thấy nguyên chuỗi class, nên không ghép động. */
export const SHAPE_CLASS: Record<NodeShape, string> = {
  circle: 'rounded-full',
  bubble: 'rounded-full',
  planet: 'rounded-full',
  squircle: 'rounded-[calc(26px*var(--tenant-radius-scale,1))]',
  diamond: 'rotate-45 scale-[0.8] rounded-[calc(18px*var(--tenant-radius-scale,1))]',
  hexagon: '[clip-path:polygon(25%_4%,75%_4%,100%_50%,75%_96%,25%_96%,0_50%)]',
  octagon: '[clip-path:polygon(30%_0,70%_0,100%_30%,100%_70%,70%_100%,30%_100%,0_70%,0_30%)]',
  shield: '[clip-path:polygon(50%_0,100%_14%,100%_58%,50%_100%,0_58%,0_14%)]',
};

/**
 * Toạ độ (phần trăm ngang, dọc) tâm các hòn đá trên ảnh bản đồ 16:9 của từng thế giới (`world-map-<slug>.webp`), theo thứ tự
 * con đường từ đầu tới cuối. Đo tay trên ảnh 1536x864 (28/11): đổi ảnh bản đồ thì đo lại. Bản đồ máy tính (`WorldStage`) đặt
 * mỗi bài của một chặng lên một hòn đá; hòn sau bài cuối là rương chặng.
 */
export const STONES: Record<WorldSlug, readonly (readonly [number, number])[]> = {
  sky: [[18, 81], [24, 69], [30, 58], [37, 50], [46, 45], [55, 37], [67, 32], [79, 26], [90, 20]],
  jungle: [[14, 85], [28, 75], [35, 63], [41, 54], [51, 43], [59, 35], [68, 27], [77, 20], [85, 13]],
  // Hòn cuối ảnh thật ở (88, 6) nằm dưới các chip của thanh trên: dùng cổng cung điện làm điểm cuối.
  ocean: [[11, 86], [24, 78], [32, 67], [42, 58], [50, 48], [58, 37], [72, 30]],
  pyramid: [[12, 93], [29, 82], [41, 70], [50, 62], [56, 52], [64, 42], [72, 33], [81, 25], [86, 14]],
  space: [[16, 84], [29, 69], [41, 58], [54, 49], [65, 40], [75, 30], [87, 24]],
  robot: [[19, 82], [28, 69], [40, 58], [51, 46], [64, 39], [73, 30], [82, 20], [90, 12]],
  ice: [[16, 85], [29, 74], [37, 64], [47, 55], [58, 46], [69, 38], [78, 30], [86, 22]],
  castle: [[8, 88], [18, 79], [28, 72], [37, 65], [45, 58], [66, 42], [73, 34], [78, 26], [83, 19]],
};

type Point = readonly [number, number];

/** Số điểm thêm tối đa giữa hai hòn đá liền nhau, tính trung bình (chủ dự án chọn 28/11: tối đa 3). Quá thì chia trang. */
export const MAX_BETWEEN = 3;

/** Sức chứa một màn: các hòn đá cộng tối đa `MAX_BETWEEN` điểm giữa mỗi hai hòn, chừa chỗ cuối cho rương hoặc nút đi tiếp. */
export const stageCapacity = (stones: readonly Point[]) => stones.length + MAX_BETWEEN * (stones.length - 1) - 1;

/** Khoảng cách giữa hai điểm, tính theo phần trăm chiều rộng ảnh (trục dọc nhân 9/16 vì ảnh 16:9). */
const dist = (a: Point, b: Point) => Math.hypot(b[0] - a[0], (b[1] - a[1]) * (9 / 16));

/** Điểm nằm ở quãng đường `d` (phần trăm chiều rộng) tính từ hòn đầu, đi dọc các đoạn thẳng nối các hòn đá. */
function along(stones: readonly Point[], d: number): Point {
  let rest = d;
  for (let i = 1; i < stones.length; i += 1) {
    const seg = dist(stones[i - 1], stones[i]);
    if (rest <= seg || i === stones.length - 1) {
      const f = seg === 0 ? 0 : Math.min(rest / seg, 1);
      return [stones[i - 1][0] + (stones[i][0] - stones[i - 1][0]) * f, stones[i - 1][1] + (stones[i][1] - stones[i - 1][1]) * f];
    }
    rest -= seg;
  }
  return stones[stones.length - 1];
}

/**
 * Chỗ đặt `count` điểm (các bài của màn, cộng rương hoặc nút đi tiếp ở cuối) trên đường của ảnh, kèm hệ số cỡ ô. Ít điểm hơn số
 * đá: rải đều trên các hòn đá, điểm cuối ở hòn cuối (cạnh công trình đích), chặng ít bài không để trống nửa đường. Nhiều hơn:
 * chia đều theo chiều dài con đường (không theo từng đoạn, vì có đoạn hai hòn rất gần nhau), ô nhỏ lại cho khỏi chồng.
 */
export function stageSpots(stones: readonly Point[], count: number): { spots: Point[]; scale: number } {
  if (count <= 1) return { spots: [stones[stones.length - 1]], scale: 1 };
  if (count <= stones.length) {
    const step = (stones.length - 1) / (count - 1);
    return { spots: Array.from({ length: count }, (_, i) => stones[Math.round(i * step)]), scale: 1 };
  }
  let total = 0;
  for (let i = 1; i < stones.length; i += 1) total += dist(stones[i - 1], stones[i]);
  const gap = total / (count - 1);
  // Ô thường rộng 4,2% chiều rộng ảnh: thu nhỏ để hai ô liền nhau cách nhau ít nhất 15% cỡ ô, không nhỏ hơn một nửa.
  const scale = Math.max(0.5, Math.min(1, (gap * 0.87) / 4.2));
  return { spots: Array.from({ length: count }, (_, i) => along(stones, i * gap)), scale };
}
