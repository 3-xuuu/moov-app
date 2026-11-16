/**
 * Bộ tính biểu thức đồ thị, KHÔNG dùng `eval` hay `new Function`.
 *
 * Lý do tồn tại: CSP của prod không có `'unsafe-eval'` (`shared/csp.ts`: chỉ dev cần cho React và HMR), mà bộ tính của
 * function-plot (math-codegen) dựng hàm bằng `new Function`, nên ở prod mọi đồ thị ném `EvalError` và học sinh chỉ thấy câu báo
 * lỗi (đã tái hiện trong trình duyệt thật; e2e chạy ở dev có `unsafe-eval` nên không bắt được). Thay vì mở `unsafe-eval` cho
 * cả trang (mất lớp phòng thủ thứ hai của CSP), ta tự tính điểm và đưa cho function-plot dạng `points`.
 *
 * Ngữ pháp trùng với api (`ActivityCodec.GRAPH_TOKEN`, `validExpression`): số, `x`, `pi`, `e`, các hàm sin cos tan asin acos
 * atan sqrt abs log ln exp floor ceil, và `+ - * / ^ ( ) ,`. `log` và `ln` đều là logarit tự nhiên (như bộ tính cũ). Có nhân
 * ngầm (`2x`, `2(x+1)`, `x(x+1)`); `^` kết hợp phải và chặt hơn dấu âm (`-x^2` là `-(x^2)`, `2^-x` hợp lệ).
 */

export type MathFunction = (x: number) => number;

const FUNCTIONS: Record<string, (value: number) => number> = {
  sin: Math.sin,
  cos: Math.cos,
  tan: Math.tan,
  asin: Math.asin,
  acos: Math.acos,
  atan: Math.atan,
  sqrt: Math.sqrt,
  abs: Math.abs,
  log: Math.log,
  ln: Math.log,
  exp: Math.exp,
  floor: Math.floor,
  ceil: Math.ceil,
};

// Cùng thứ tự chọn nhánh với api: "asin" trước "sin", "exp" trước "e".
const TOKEN = /\s+|\d+(?:\.\d+)?|asin|acos|atan|sin|cos|tan|sqrt|abs|log|ln|exp|floor|ceil|pi|x|e|[-+*/^(),]/y;
const MAX_DEPTH = 64;

type Node = MathFunction;

function tokenize(source: string): string[] {
  const tokens: string[] = [];
  TOKEN.lastIndex = 0;
  while (TOKEN.lastIndex < source.length) {
    const match = TOKEN.exec(source);
    if (!match) throw new Error('ký tự không hợp lệ');
    if (match[0].trim() !== '') tokens.push(match[0]);
  }
  return tokens;
}

const isNumber = (token: string) => /^\d/.test(token);
const startsAtom = (token: string | undefined) =>
  token !== undefined && (isNumber(token) || token === 'x' || token === 'pi' || token === 'e' || token === '(' || token in FUNCTIONS);

class Parser {
  private position = 0;
  private depth = 0;

  constructor(private readonly tokens: string[]) {}

  parse(): Node {
    const node = this.expression();
    if (this.position !== this.tokens.length) throw new Error('thừa ký tự');
    return node;
  }

  private peek(): string | undefined {
    return this.tokens[this.position];
  }

  private next(): string {
    const token = this.tokens[this.position++];
    if (token === undefined) throw new Error('thiếu vế');
    return token;
  }

  private expression(): Node {
    let left = this.term();
    while (this.peek() === '+' || this.peek() === '-') {
      const add = this.next() === '+';
      const a = left;
      const b = this.term();
      left = add ? (x) => a(x) + b(x) : (x) => a(x) - b(x);
    }
    return left;
  }

  private term(): Node {
    let left = this.unary();
    for (;;) {
      const token = this.peek();
      const a = left;
      if (token === '*' || token === '/') {
        this.next();
        const b = this.unary();
        left = token === '*' ? (x) => a(x) * b(x) : (x) => a(x) / b(x);
      } else if (startsAtom(token)) {
        // Nhân ngầm: 2x, 2(x+1), x(x+1), 3sin(x).
        const b = this.unary();
        left = (x) => a(x) * b(x);
      } else {
        return left;
      }
    }
  }

  private unary(): Node {
    const token = this.peek();
    if (token === '-') {
      this.next();
      const operand = this.enter(() => this.unary());
      return (x) => -operand(x);
    }
    if (token === '+') {
      this.next();
      return this.enter(() => this.unary());
    }
    return this.power();
  }

  private power(): Node {
    const base = this.atom();
    if (this.peek() !== '^') return base;
    this.next();
    // Số mũ là unary: kết hợp phải (2^3^2 = 2^9) và cho phép dấu âm (2^-x).
    const exponent = this.enter(() => this.unary());
    return (x) => Math.pow(base(x), exponent(x));
  }

  private atom(): Node {
    const token = this.next();
    if (isNumber(token)) {
      const value = Number(token);
      return () => value;
    }
    if (token === 'x') return (x) => x;
    if (token === 'pi') return () => Math.PI;
    if (token === 'e') return () => Math.E;
    if (token in FUNCTIONS) {
      const apply = FUNCTIONS[token];
      if (this.next() !== '(') throw new Error('hàm thiếu ngoặc');
      const argument = this.enter(() => this.expression());
      if (this.next() !== ')') throw new Error('thiếu ngoặc đóng');
      return (x) => apply(argument(x));
    }
    if (token === '(') {
      const inner = this.enter(() => this.expression());
      if (this.next() !== ')') throw new Error('thiếu ngoặc đóng');
      return inner;
    }
    throw new Error('không hiểu ký hiệu');
  }

  /** Chặn lồng quá sâu (ngoặc, dấu âm, số mũ) để chuỗi lạ không làm tràn ngăn xếp. */
  private enter<T>(parse: () => T): T {
    if (++this.depth > MAX_DEPTH) throw new Error('lồng quá sâu');
    try {
      return parse();
    } finally {
      this.depth--;
    }
  }
}

/** @throws Error nếu biểu thức sai ngữ pháp. Kết quả có thể là NaN hay vô cực tại một số x (chia cho 0, căn số âm). */
export function compileExpression(source: string): MathFunction {
  return new Parser(tokenize(source)).parse();
}

export type Point = [number, number];

/**
 * Lấy mẫu hàm trên [xMin, xMax] thành các đoạn liền nét. Điểm không xác định (NaN, vô cực) và bước nhảy qua tiệm cận (hai điểm
 * kề nhau ở hai phía ngoài khung dọc: tan, 1/x) cắt đoạn, để không có nét dọc nối hai nhánh. Giá trị rất lớn bị kẹp quanh khung
 * (không đưa toạ độ cỡ 1e300 vào SVG).
 */
export function sampleSegments(fn: MathFunction, xMin: number, xMax: number, yMin: number, yMax: number, samples = 600): Point[][] {
  const margin = (yMax - yMin) * 10;
  const low = yMin - margin;
  const high = yMax + margin;
  const segments: Point[][] = [];
  let current: Point[] = [];
  let previous: number | null = null;
  const flush = () => {
    if (current.length >= 2) segments.push(current);
    current = [];
  };
  for (let i = 0; i <= samples; i++) {
    const x = xMin + ((xMax - xMin) * i) / samples;
    const y = fn(x);
    if (!Number.isFinite(y)) {
      flush();
      previous = null;
      continue;
    }
    if (previous !== null && ((previous > yMax && y < yMin) || (previous < yMin && y > yMax))) flush();
    current.push([x, Math.min(high, Math.max(low, y))]);
    previous = y;
  }
  flush();
  return segments;
}
