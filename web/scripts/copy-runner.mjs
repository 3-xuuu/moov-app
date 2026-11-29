// Sao chép Pyodide (Python) và QuickJS (JavaScript) từ node_modules vào public/runner/vendor (U19). Chạy trước dev và build (package.json: predev, prebuild).
// Thư mục vendor KHÔNG nằm trong git (hơn 12 MB nhị phân sinh ra từ gói npm đã khoá phiên bản); `public/runner/frame.html` và `runner.js` là mã của ta, nằm trong git.
import { copyFileSync, mkdirSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const out = join(root, 'public', 'runner', 'vendor');
const pyodide = join(root, 'node_modules', 'pyodide');
const quickjs = join(root, 'node_modules', 'quickjs-emscripten', 'dist');

mkdirSync(join(out, 'pyodide'), { recursive: true });
for (const file of ['pyodide.js', 'pyodide.asm.js', 'pyodide.asm.wasm', 'python_stdlib.zip', 'pyodide-lock.json']) {
  const from = join(pyodide, file);
  if (!existsSync(from)) throw new Error(`Thiếu ${from}: chạy npm ci`);
  copyFileSync(from, join(out, 'pyodide', file));
}
const globalBundle = join(quickjs, 'index.global.js');
if (!existsSync(globalBundle)) throw new Error(`Thiếu ${globalBundle}: chạy npm ci`);
copyFileSync(globalBundle, join(out, 'quickjs.global.js'));
