'use strict';
/*
 * Bộ chạy mã của bài lập trình bằng chữ (B27, U19). Trang `frame.html` được app nhúng bằng <iframe sandbox="allow-scripts"> và có header riêng
 * `Content-Security-Policy: sandbox allow-scripts; ...` (next.config.mjs), nên có origin mờ: không đọc được cookie, không gọi được api của Moov bằng phiên của
 * em, chỉ nói chuyện với app qua postMessage. Python chạy bằng Pyodide, JavaScript bằng QuickJS-wasm (cả hai đặt dưới /runner/vendor, chỉ tải khi mở bài).
 *
 * Giao thức (app -> khung): {type:'run', id, language:'PYTHON'|'JAVASCRIPT', code, inputs:[chuỗi], limitMs}
 *            (khung -> app): {type:'ready'}; mỗi test {type:'test', id, index, output, error, timedOut}; hết thì {type:'done', id}; lỗi nạp bộ chạy {type:'failed', id, message}.
 * Quá giờ: JavaScript bị QuickJS ngắt đúng hạn (interrupt handler). Python không ngắt được vòng lặp vô hạn trên cùng luồng, nên APP là bên dừng: hết hạn mà chưa
 * có kết quả thì app huỷ cả iframe và dựng lại (xem runnerHost.ts). Bộ chạy này không giữ trạng thái giữa các test: mỗi test một không gian tên mới.
 */
(() => {
  const BASE = new URL('./vendor/', location.href).href;
  const MAX_OUTPUT = 5000;
  const engines = {};

  function loadScript(src) {
    return new Promise((resolve, reject) => {
      const script = document.createElement('script');
      script.src = src;
      script.onload = () => resolve();
      script.onerror = () => reject(new Error('Không tải được ' + src));
      document.head.appendChild(script);
    });
  }

  // Python chạy trong một Worker tạo từ Blob (origin mờ không tạo được Worker từ URL): luồng chính của khung luôn rảnh, nên quá giờ thì khung TỰ dừng Worker (terminate) và
  // dựng lại ở test sau; vòng lặp vô hạn hay bom bộ nhớ không làm treo khung hay trang cha. App vẫn có chốt thứ hai: huỷ cả iframe (runnerHost.ts).
  const WORKER_SOURCE = `
    'use strict';
    const MAX_OUTPUT = ${MAX_OUTPUT};
    let py = null;
    self.onmessage = async (event) => {
      const message = event.data;
      try {
        if (message.type === 'init') {
          importScripts(message.base + 'pyodide/pyodide.js');
          py = await self.loadPyodide({ indexURL: message.base + 'pyodide/' });
          self.postMessage({ type: 'ready' });
          return;
        }
        const lines = message.input === '' ? [] : message.input.replace(/\\r\\n?/g, '\\n').split('\\n');
        let next = 0;
        py.setStdin({ stdin: () => (next < lines.length ? lines[next++] : undefined) });
        // Ghi theo byte và giải mã ở cuối: dòng cuối không có xuống dòng (print(x, end=''), sys.stdout.write) vẫn có mặt. Chỉ giữ MAX_OUTPUT ký tự đầu: chương trình in vô hạn không làm phình bộ nhớ.
        const decoder = new TextDecoder();
        let text = '';
        py.setStdout({ write: (buffer) => { if (text.length < MAX_OUTPUT) text += decoder.decode(buffer, { stream: true }); return buffer.length; } });
        py.setStderr({ write: (buffer) => buffer.length });
        const globals = py.globals.get('dict')();
        let error = null;
        try {
          py.runPython(message.code, { globals });
        } catch (e) {
          const detail = String(e && e.message ? e.message : e);
          if (!/SystemExit/.test(detail)) error = detail.slice(-800);
        } finally {
          globals.destroy();
        }
        // sys.stdout của Python giữ dòng cuối chưa có xuống dòng trong bộ đệm của nó: đẩy ra trước khi lấy kết quả, kẻo nó trôi sang test sau.
        try { py.runPython('import sys; sys.stdout.flush(); sys.stderr.flush()'); } catch (e) { /* không có gì để đẩy */ }
        text += decoder.decode();
        self.postMessage({ type: 'result', id: message.id, output: text.slice(0, MAX_OUTPUT), error });
      } catch (e) {
        self.postMessage({ type: 'failed', message: String(e && e.message ? e.message : e) });
      }
    };
  `;

  function python() {
    engines.python ??= new Promise((resolve, reject) => {
      const worker = new Worker(URL.createObjectURL(new Blob([WORKER_SOURCE], { type: 'text/javascript' })));
      worker.onmessage = (event) => {
        if (event.data.type === 'ready') resolve(worker);
        else reject(new Error(event.data.message || 'Không khởi động được Python'));
      };
      worker.onerror = () => reject(new Error('Không khởi động được Python'));
      worker.postMessage({ type: 'init', base: BASE });
    }).catch((error) => {
      engines.python = null;
      throw error;
    });
    return engines.python;
  }

  function javascript() {
    engines.js ??= (async () => {
      await loadScript(BASE + 'quickjs.global.js');
      return globalThis.QJS.getQuickJS();
    })();
    return engines.js;
  }

  const linesOf = (input) => (input === '' ? [] : input.replace(/\r\n?/g, '\n').split('\n'));
  const clip = (text) => (text.length > MAX_OUTPUT ? text.slice(0, MAX_OUTPUT) : text);

  /** Một test Python trong Worker, hạn `limitMs`: quá hạn thì dừng Worker (mã dừng hẳn) và test sau dùng Worker mới. */
  function runPython(worker, code, input, limitMs) {
    return new Promise((resolve) => {
      const id = String(Math.random());
      const timer = setTimeout(() => {
        worker.terminate();
        engines.python = null;
        resolve({ output: null, error: null, timedOut: true });
      }, limitMs + 500);
      worker.onmessage = (event) => {
        const message = event.data;
        if (message.id !== id && message.type !== 'failed') return;
        clearTimeout(timer);
        if (message.type === 'failed') {
          worker.terminate();
          engines.python = null;
          resolve({ output: null, error: String(message.message).slice(0, 800), timedOut: false });
        } else {
          resolve({ output: clip(message.output), error: message.error, timedOut: false });
        }
      };
      worker.postMessage({ type: 'run', id, code, input });
    });
  }

  function runJavaScript(quickjs, code, input, limitMs) {
    const runtime = quickjs.newRuntime();
    runtime.setMemoryLimit(32 * 1024 * 1024);
    runtime.setMaxStackSize(512 * 1024);
    runtime.setInterruptHandler(globalThis.QJS.shouldInterruptAfterDeadline(Date.now() + limitMs));
    const context = runtime.newContext();
    const lines = linesOf(input);
    let next = 0;
    const out = [];
    try {
      const show = (handle) => {
        // In mọi giá trị như String(), KHỚP trình chạy của ai-service (src/runner/engines.ts, nơi kiểm lời giải mẫu và đầu ra mong đợi): mảng [1, 2] in "1,2",
        // đối tượng in "[object Object]". Đổi sang JSON hay dạng của console Node thì đầu ra mong đợi AI sinh ra không còn khớp bài của em.
        const value = context.dump(handle);
        return typeof value === 'string' ? value : String(value);
      };
      const log = context.newFunction('log', (...args) => {
        out.push(args.map(show).join(' '));
      });
      const consoleObject = context.newObject();
      context.setProp(consoleObject, 'log', log);
      context.setProp(context.global, 'console', consoleObject);
      const readline = context.newFunction('readline', () => (next < lines.length ? context.newString(lines[next++]) : context.null));
      context.setProp(context.global, 'readline', readline);
      log.dispose();
      consoleObject.dispose();
      readline.dispose();
      const result = context.evalCode(code, 'main.js');
      if (result.error) {
        const dumped = context.dump(result.error);
        result.error.dispose();
        const message = dumped && dumped.message ? String(dumped.message) : String(dumped);
        const timedOut = /interrupted/i.test(message);
        return { output: clip(out.join('\n')), error: timedOut ? null : message.slice(0, 800), timedOut };
      }
      result.value.dispose();
      return { output: clip(out.join('\n')), error: null, timedOut: false };
    } finally {
      context.dispose();
      runtime.dispose();
    }
  }

  async function run(message) {
    const { id, language, code, inputs, limitMs } = message;
    let engine;
    try {
      engine = language === 'PYTHON' ? null : await javascript();
      if (language === 'PYTHON') await python();
    } catch (error) {
      parent.postMessage({ type: 'failed', id, message: String(error && error.message ? error.message : error) }, '*');
      return;
    }
    for (let index = 0; index < inputs.length; index++) {
      const input = String(inputs[index]);
      let result;
      if (language === 'PYTHON') {
        // Worker có thể vừa bị dừng ở test trước: dựng lại (tải lại Pyodide) rồi chạy.
        try {
          result = await runPython(await python(), code, input, limitMs);
        } catch (error) {
          parent.postMessage({ type: 'failed', id, message: String(error && error.message ? error.message : error) }, '*');
          return;
        }
      } else {
        result = runJavaScript(engine, code, input, limitMs);
      }
      parent.postMessage({ type: 'test', id, index, ...result }, '*');
    }
    parent.postMessage({ type: 'done', id }, '*');
  }

  window.addEventListener('message', (event) => {
    // Chỉ nghe trang cha (app); bài của em có thể tự gửi message từ trong khung nhưng không tới được đây từ nơi khác.
    if (event.source !== parent) return;
    const message = event.data;
    if (!message || message.type !== 'run' || typeof message.id !== 'string' || typeof message.code !== 'string' || !Array.isArray(message.inputs)) return;
    if (message.language !== 'PYTHON' && message.language !== 'JAVASCRIPT') return;
    void run({ ...message, limitMs: Math.min(10_000, Math.max(100, Number(message.limitMs) || 3000)) });
  });
  parent.postMessage({ type: 'ready' }, '*');
})();
