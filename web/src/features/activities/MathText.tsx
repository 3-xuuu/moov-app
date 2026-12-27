import dynamic from 'next/dynamic';

const Formula = dynamic(() => import('./Formula'), { ssr: false, loading: () => <span aria-hidden="true" className="inline-block h-[1em] w-12 animate-pulse rounded bg-raised align-middle" /> });

/** Tách chữ quanh công thức `$$...$$`: phần tử lẻ là công thức (còn cả dấu `$$`). */
const MATH_PARTS = /(\$\$[^$]+\$\$)/;

/**
 * Chữ thường có công thức `$$...$$` trong dòng: đáp án trắc nghiệm và lời giải. KHÁC khối chữ của bài (`BlockView`): không đọc Markdown, nên `*`, `_`, `#` trong bài đã lưu hiện nguyên như
 * cũ. Không có công thức thì trả lại đúng chuỗi đó và không tải KaTeX.
 */
export function MathText({ text }: { text: string }) {
  if (!text.includes('$$')) return text;
  return text.split(MATH_PARTS).map((part, index) =>
    index % 2 === 1 ? (
      // Công thức dài hơn màn hình điện thoại thì cuộn ngang trong khung của nó; đệm 5px vì KaTeX vẽ căn, tích phân cao hơn dòng chữ vài px, không đệm thì khung cuộn cắt mất.
      <span key={index} className="inline-block max-w-full overflow-x-auto overflow-y-hidden py-[5px] align-middle">
        <Formula tex={part.slice(2, -2)} />
      </span>
    ) : (
      part
    ),
  );
}
