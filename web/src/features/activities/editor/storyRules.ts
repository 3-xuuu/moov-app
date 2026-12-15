// Luật của khối dẫn chuyện SAY, STEP ở trang CONTENT (Nhóm 13). Hàm thuần, KHÔNG import gì ngoài kiểu: Playwright kiểm không cần trình duyệt. Cùng luật với `ActivityCodec.canonicalPageBlocks`
// và `Block.Say`, `Block.Step` ở api (api vẫn kiểm lại); đổi một bên thì đổi bên kia.

/** Số ký tự tối đa lời robot (SAY) và một bước thử tay (STEP). */
export const SAY_MAX = 160;
export const STEP_MAX = 300;

/** Mã lỗi; `n` là số thứ tự (từ 1) của khối sai trong danh sách khối của trang. */
export type StoryCode = 'storySayEmpty' | 'storySayLong' | 'storyStepEmpty' | 'storyStepLong' | 'storyStepFirst' | 'storyOnlyContent';
export type StoryProblem = { code: StoryCode; n: number };

/** Khối ở mức tối thiểu cần để kiểm: loại và chữ (khối chữ thường không có `text`). */
export type StoryBlock = { type: string; text?: string };

/**
 * Kiểm danh sách khối của một trang.
 * - Chỉ CONTENT được có SAY, STEP (`content` false mà có thì lỗi `storyOnlyContent`).
 * - SAY không trống và không quá 160 ký tự, STEP không trống và không quá 300 (đếm ký tự như api: đơn vị UTF-16, trước khi bỏ khoảng trắng hai đầu).
 * - Trang có SAY thì STEP không đứng trước SAY đầu tiên (app dựng cảnh theo SAY; STEP mồ côi không có cảnh chứa nó).
 */
export function storyProblem(blocks: readonly StoryBlock[], content: boolean): StoryProblem | null {
  const usesSay = blocks.some((block) => block.type === 'SAY');
  let seenSay = false;
  for (const [index, block] of blocks.entries()) {
    const n = index + 1;
    if (block.type !== 'SAY' && block.type !== 'STEP') continue;
    if (!content) return { code: 'storyOnlyContent', n };
    const text = block.text ?? '';
    if (block.type === 'SAY') {
      seenSay = true;
      if (text.trim() === '') return { code: 'storySayEmpty', n };
      if (text.length > SAY_MAX) return { code: 'storySayLong', n };
    } else {
      if (text.trim() === '') return { code: 'storyStepEmpty', n };
      if (text.length > STEP_MAX) return { code: 'storyStepLong', n };
      if (usesSay && !seenSay) return { code: 'storyStepFirst', n };
    }
  }
  return null;
}
