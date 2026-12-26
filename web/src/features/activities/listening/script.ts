/** Chữ máy đọc nhận (và trung tâm trả tiền theo số ký tự của nó): NFKC, gộp khoảng trắng, bỏ khoảng trắng hai đầu, như `ListeningScripts.normalize` của api. */
export const normalizeLine = (text: string): string => text.normalize('NFKC').replace(/\s+/g, ' ').trim();

/**
 * Băm lời băng, cùng cách với api: SHA-256 hex của các dòng `giọng|chữ` nối bằng xuống dòng; chữ chuẩn hoá NFKC, gộp khoảng trắng, bỏ khoảng trắng hai đầu.
 * Khác `audioScriptHash` lưu lúc tạo bằng AI thì âm thanh đã cũ.
 */
export async function scriptHash(lines: { voice: string; text: string }[]): Promise<string> {
  const source = lines.map((line) => `${line.voice}|${normalizeLine(line.text)}`).join('\n');
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(source));
  return Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, '0')).join('');
}

/** Đoán tiếng của lời băng để chọn sẵn giọng đọc (giáo viên đổi được): có chữ riêng của tiếng Việt thì là tiếng Việt, còn lại tiếng Anh. */
export function guessLanguage(text: string): 'vi' | 'en' {
  return /[ăđơưảạầấậẩẫằắặẳẵẻẽẹềếểễệỉĩịỏọồốổỗộờớởỡợủũụừứửữựỳỵỷỹ]/i.test(text.normalize('NFC')) ? 'vi' : 'en';
}
