/**
 * Tô màu mã chỉ để đọc (L1): bộ tách từ nhỏ cho JavaScript và Python, không phải bộ phân tích cú pháp. Chỉ cần đúng với mã do `toJavaScript` và `toPython` sinh ra;
 * mã lạ vẫn hiện được (từ không nhận ra là `plain`). Không dùng thư viện: mã này không bao giờ chạy và không đi đâu ngoài màn hình.
 */
export type CodeLanguage = 'javascript' | 'python';
export type TokenKind = 'comment' | 'string' | 'number' | 'keyword' | 'plain';
export type Token = { text: string; kind: TokenKind };

const KEYWORDS: Record<CodeLanguage, ReadonlySet<string>> = {
  javascript: new Set(['let', 'function', 'if', 'else', 'for', 'while', 'true', 'false', 'return']),
  python: new Set(['def', 'if', 'else', 'for', 'while', 'in', 'range', 'True', 'False', 'and', 'or', 'not', 'global', 'pass', 'import']),
};

/** Chuỗi, chú thích, số, từ khoá và phần còn lại, theo thứ tự ưu tiên. Mỗi ký tự thuộc đúng một token (ghép lại ra đúng mã gốc). */
export function tokenize(code: string, language: CodeLanguage): Token[] {
  const comment = language === 'javascript' ? '\\/\\/[^\\n]*' : '#[^\\n]*';
  const string = language === 'javascript' ? '"(?:[^"\\\\\\n]|\\\\.)*"|`(?:[^`\\\\]|\\\\.)*`' : '"(?:[^"\\\\\\n]|\\\\.)*"';
  const pattern = new RegExp(`(${comment})|(${string})|(\\b\\d+(?:\\.\\d+)?(?:e[+-]?\\d+)?\\b)|(\\b[A-Za-z_][A-Za-z0-9_]*\\b)|([^]|$)`, 'g');
  const tokens: Token[] = [];
  const push = (text: string, kind: TokenKind) => {
    const last = tokens[tokens.length - 1];
    if (last && last.kind === kind && kind === 'plain') last.text += text;
    else tokens.push({ text, kind });
  };
  for (const match of code.matchAll(pattern)) {
    if (match[0] === '') continue;
    if (match[1] !== undefined) push(match[1], 'comment');
    else if (match[2] !== undefined) push(match[2], 'string');
    else if (match[3] !== undefined) push(match[3], 'number');
    else if (match[4] !== undefined) push(match[4], KEYWORDS[language].has(match[4]) ? 'keyword' : 'plain');
    else push(match[5], 'plain');
  }
  return tokens;
}
