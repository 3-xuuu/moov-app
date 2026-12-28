/**
 * Bản dịch thiếu khoá thì lấy bản tiếng Anh (B29): khu Moov admin, Điều khoản và Chính sách bảo mật chỉ có tiếng Anh ở bốn ngôn ngữ mới. File này không import gì để `node --test` chạy được.
 */
export type Tree = { [key: string]: string | Tree };

function merge(base: Tree, own: Tree): Tree {
  const result: Tree = { ...base };
  for (const [key, value] of Object.entries(own)) {
    const under = result[key];
    result[key] = typeof value === 'object' && typeof under === 'object' ? merge(under, value) : value;
  }
  return result;
}

const merged = new WeakMap<Tree, { base: Tree; result: Tree }>();

/**
 * Gộp MỘT lần cho mỗi ngôn ngữ trong tiến trình: nhớ theo chính object của module JSON. Dev sửa file thì `import()` trả object mới nên tự gộp lại (hot reload vẫn chạy).
 */
export function withFallback(base: Tree, own: Tree): Tree {
  const hit = merged.get(own);
  if (hit?.base === base) return hit.result;
  const result = merge(base, own);
  merged.set(own, { base, result });
  return result;
}
