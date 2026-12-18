/**
 * Câu trả lời của mọi loại câu Đấu trường là MỘT số nguyên (cùng `AnswerCode` của api): loại nhiều ô (xếp thứ tự, nối cặp, điền chỗ trống) gộp mã mục của từng ô theo cơ số n
 * (n là số mục trong kho): `answer = d0 + d1*n + d2*n^2 + ...`, ô 0 là chữ số thấp nhất.
 */
export function encodeAnswer(digits: number[], base: number): number {
  let out = 0;
  let weight = 1;
  for (const digit of digits) {
    out += digit * weight;
    weight *= base;
  }
  return out;
}

export function decodeAnswer(answer: number, base: number, slots: number): number[] {
  const digits: number[] = [];
  let rest = answer;
  for (let index = 0; index < slots; index += 1) {
    digits.push(rest % base);
    rest = Math.floor(rest / base);
  }
  return digits;
}
