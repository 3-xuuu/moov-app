import { COMPONENT_DEFS, SCREEN, SPRITES, clampSlider, screenOf, screensOf, typeOf, type Expr, type Project, type PropValue, type Stmt } from './model';
import { MAX_FRAME_EVENTS, bounce, canvasSize, hitTest, normalizeHeading, overlappingPairs, pushShape, spriteSize, step, type Box, type Shape } from './game';
import { TinyDb, memoryBackend } from './tinyDb';

/**
 * Bộ chạy dự án Xưởng App (B28, U20), thuần TypeScript: duyệt cây lệnh của `blocks` trên trạng thái thuộc tính của thành phần. KHÔNG có `eval`, `Function` hay gọi mạng:
 * mỗi loại khối là một nhánh `switch`, lệnh lạ bị từ chối. Mỗi sự kiện chạy tối đa {@link STEP_LIMIT} bước (mỗi lệnh và mỗi khối giá trị là một bước): vòng lặp vô hạn
 * dừng với lỗi dễ hiểu thay vì treo trang. Hiệu ứng ra ngoài (âm thanh) đi qua {@link Host}; đổi thuộc tính báo qua `onChange`.
 */
export const STEP_LIMIT = 5000;
/** Số màn hình xếp chồng tối đa (mở màn mới chồng lên màn cũ, `close_screen` quay lại) và số lần đổi màn nối nhau trong một sự kiện: chặn hai màn mở nhau mãi. */
const MAX_SCREEN_STACK = 10;
const MAX_SCREEN_SWITCHES = 20;
/** Độ sâu gọi thủ tục lồng nhau tối đa (chặn thủ tục tự gọi mãi, ngoài trần số bước). */
const MAX_CALL_DEPTH = 20;
const MAX_LIST = 1000;
/** Chữ trong hộp thoại và lời đọc: cắt cho gọn, người xem không cần hơn. */
const MAX_SPOKEN = 200;
/** Tổng số phần tử (kể cả lồng nhau) của một danh sách được giữ, và độ sâu lồng tối đa: chặn danh sách chia sẻ bung thành hàng triệu phần tử khi in ra. */
const MAX_NODES = 5000;
const MAX_DEPTH = 32;

export type Value = number | string | boolean | Value[];

/** Lỗi lúc chạy (câu tiếng Việt cho em đọc). */
export class RuntimeError extends Error {}

export type Host = {
  onChange: () => void;
  onError: (message: string) => void;
  playSound: (componentId: string) => void;
  stopSound: (componentId: string) => void;
  /** Hộp thoại của Notifier: báo một câu, hay hỏi chọn một trong hai (em chọn xong thì host gọi {@link AppRuntime.choose}). */
  showAlert: (message: string) => void;
  showChoose: (componentId: string, message: string, first: string, second: string) => void;
  /** Đọc to bằng TextToSpeech (máy không hỗ trợ thì host báo lỗi qua `onError`). */
  speak: (text: string) => void;
  stopSpeaking: () => void;
  /** Kho của TinyDB (xem `tinyDb.ts`). Thiếu thì mỗi lần chạy có kho riêng trong bộ nhớ (Studio, test). */
  data?: TinyDb;
  /** Lệnh tới cảm biến (K9a): đếm bước, mở máy quét, nghe một câu. Kết quả về qua {@link AppRuntime.feedSensor} và {@link AppRuntime.deliverText}. Thiếu thì lệnh không làm gì. */
  sensors?: { pedometer: (action: 'start' | 'stop' | 'reset') => void; scan: (componentId: string) => void; listen: (componentId: string) => void };
  /** Dịch của Translator (K9): host gọi api rồi trả kết quả qua {@link AppRuntime.deliverText}, hoặc báo lỗi qua `onError` (không có sự kiện). Thiếu thì `Translate` báo lỗi dễ hiểu. */
  translate?: (componentId: string, text: string, targetLanguage: string) => void;
};

/** Giá trị cảm biến bộ chạy nhận (làm tròn ở {@link AppRuntime.feedSensor}). Thuộc tính cùng tên với `COMPONENT_DEFS`. */
export type SensorReading = Record<string, number>;

export class AppRuntime {
  /** Thuộc tính hiện tại của từng thành phần (đã gồm giá trị em đổi bằng khối và gõ vào ô nhập). */
  readonly props = new Map<string, Record<string, PropValue>>();
  private readonly vars = new Map<string, Value>();
  /** Tham số của các thủ tục đang chạy (khung trên cùng là thủ tục hiện tại); che biến toàn cục cùng tên. */
  private readonly frames: Map<string, Value>[] = [];
  private steps = 0;
  private stopped = false;
  /** Hình đã vẽ lên từng Canvas (Canvas.Draw...), để RunnerView vẽ lại. */
  readonly shapes = new Map<string, Shape[]>();
  /** Vị trí chính xác (số lẻ) của nhân vật đang chạy: thuộc tính X, Y chỉ giữ số nguyên đã làm tròn, nên di chuyển chậm không bị làm tròn mất. */
  private readonly exact = new Map<string, { x: number; y: number }>();
  /** Các cặp nhân vật đang chồng nhau (chỉ báo `CollidedWith` lúc BẮT ĐẦU chồng). */
  private touching = new Set<string>();
  /** Sự kiện chạm cạnh chờ báo (tối đa {@link MAX_FRAME_EVENTS} mỗi khung hình). */
  private readonly edgeQueue: { id: string; edge: string }[] = [];
  /** Nhân vật (hay Canvas) em đang kéo bằng ngón tay hay chuột. */
  private drag: { canvas: string; sprite: string | null } | null = null;
  /** Một trình xử lý bị lỗi thì nhân vật dừng di chuyển tới khi chạy lại (lỗi không lặp lại mỗi khung hình). */
  private errored = false;
  /** Màn hình đang hiện, và các màn bên dưới nó (màn mở trước). Dự án cũ chỉ có `Screen1`. */
  private current = SCREEN;
  private readonly stack: string[] = [];
  /** Đổi màn xin trong lúc chạy một sự kiện: làm SAU khi sự kiện xong (không chạy `Initialize` của màn mới lồng trong sự kiện cũ). */
  private pending: { kind: 'open'; screen: string } | { kind: 'close' } | null = null;

  /** @param media id ảnh và âm thanh của bài: thuộc tính Picture, Source chỉ nhận những id này */
  constructor(private readonly project: Project, private readonly host: Host, private readonly media: ReadonlySet<string> = new Set()) {
    for (const component of project.design.components) {
      const defaults = Object.fromEntries(COMPONENT_DEFS[component.type].props.map((def) => [def.name, def.initial]));
      const bag = { ...defaults, ...component.props };
      // Thanh trượt luôn nằm giữa hai đầu ngay từ đầu (giá trị mặc định 50 không được vượt Max).
      if (component.type === 'Slider') bag.Value = clampSlider(bag.Min, bag.Max, bag.Value);
      this.props.set(component.id, bag);
    }
    // Nhân vật đặt ngoài khung (thiết kế cũ, hay khung thu nhỏ sau khi đặt) được kéo vào trong khung ngay từ đầu: nằm ngoài thì không chạm được và không bao giờ chạm cạnh.
    for (const component of project.design.components) if (SPRITES.includes(component.type) && component.parent) this.place(component.id, this.num(component.id, 'X'), this.num(component.id, 'Y'));
  }

  /** Màn hình đang hiện. */
  get screen(): string {
    return this.current;
  }

  /** Khai biến toàn cục theo thứ tự rồi chạy `Screen1.Initialize`. */
  start() {
    this.guard(() => {
      this.steps = 0;
      for (const block of this.project.blocks) if (block.type === 'declare') this.vars.set(block.name, own(this.eval(block.value)));
    });
    this.fire(SCREEN, 'Initialize');
  }

  stop() {
    this.stopped = true;
  }

  get(component: string, prop: string): PropValue {
    return this.props.get(component)?.[prop] ?? '';
  }

  /** Giá trị em gõ vào ô nhập: đổi `Text` rồi gọi `TextChanged`. */
  typeInto(component: string, text: string) {
    this.props.get(component)!.Text = text.slice(0, 500);
    this.host.onChange();
    this.fire(component, 'TextChanged');
  }

  /** Em kéo thanh trượt: giá trị bị kẹp giữa hai đầu, rồi gọi `ValueChanged`. */
  slide(component: string, raw: number) {
    this.setProp(component, 'Value', raw);
    this.fire(component, 'ValueChanged');
  }

  /** Em bật hay tắt ô chọn: đổi `Checked` rồi gọi `Changed`. */
  toggle(component: string, checked: boolean) {
    this.props.get(component)!.Checked = checked;
    this.host.onChange();
    this.fire(component, 'Changed');
  }

  /**
   * Cảm biến (K9a) có số đo mới: ghi thuộc tính chỉ-chạy rồi gọi sự kiện của MỌI thành phần loại đó đang bật ở màn đang hiện (như Timer và ShakeSensor).
   * `Pedometer` không có sự kiện: chỉ cập nhật `SimpleSteps`. Số đo được làm tròn (cảm biến thật báo hàng chục chữ số lẻ, chữ số thừa chỉ làm khối so sánh khó hiểu).
   */
  feedSensor(type: 'AccelerometerSensor' | 'OrientationSensor' | 'Pedometer' | 'LocationSensor', reading: SensorReading) {
    const event = COMPONENT_DEFS[type].events[0];
    const digits = type === 'LocationSensor' ? 5 : type === 'AccelerometerSensor' ? 1 : 0;
    const scale = 10 ** digits;
    for (const component of this.project.design.components) {
      if (component.type !== type || screenOf(component) !== this.current) continue;
      const bag = this.props.get(component.id);
      if (!bag || bag.Enabled === false) continue;
      for (const def of COMPONENT_DEFS[type].props) {
        const value = reading[def.name];
        if (def.runtime && typeof value === 'number' && Number.isFinite(value)) bag[def.name] = Math.round(value * scale) / scale;
      }
      this.host.onChange();
      if (event) this.fire(component.id, event);
    }
  }

  /** Kết quả quét mã, nhận giọng nói hay dịch: ghi `Result` (chỉ trong bộ nhớ, tối đa 500 ký tự) rồi gọi `AfterScan`, `AfterGettingText` hay `AfterTranslate`. Màn đã đóng thì bỏ. */
  deliverText(component: string, text: string) {
    const bag = this.props.get(component);
    const owner = this.project.design.components.find((c) => c.id === component);
    if (!bag || !owner || screenOf(owner) !== this.current) return;
    bag.Result = text.slice(0, 500);
    this.host.onChange();
    this.fire(component, owner.type === 'BarcodeScanner' ? 'AfterScan' : owner.type === 'Translator' ? 'AfterTranslate' : 'AfterGettingText');
  }

  /** Em chọn trong hộp thoại hỏi của Notifier: ghi `Choice` rồi gọi `AfterChoosing`. */
  choose(component: string, choice: string) {
    const bag = this.props.get(component);
    if (!bag) return;
    // Hộp hỏi từ màn đã đóng: chọn xong không chạy trình xử lý của màn không còn hiện (hẹn giờ, lắc, chạm đều chỉ chạy ở màn đang hiện).
    const owner = this.project.design.components.find((c) => c.id === component);
    if (owner && screenOf(owner) !== this.current) return;
    bag.Choice = choice.slice(0, 500);
    this.fire(component, 'AfterChoosing');
  }

  // ── Khung vẽ và nhân vật (A4) ───────────────────────────────────────────

  private num(id: string, prop: string, fallback = 0): number {
    const value = this.props.get(id)?.[prop];
    return typeof value === 'number' && Number.isFinite(value) ? value : fallback;
  }

  private canvasBounds(canvas: string) {
    return canvasSize(this.props.get(canvas) ?? {});
  }

  private spritesOf(canvas: string) {
    return this.project.design.components.filter((c) => c.parent === canvas && SPRITES.includes(c.type));
  }

  /** Hộp của một nhân vật (dùng vị trí chính xác nếu nhân vật đang chạy). */
  private box(id: string): Box {
    const component = this.project.design.components.find((c) => c.id === id)!;
    const props = this.props.get(id)!;
    const at = this.exact.get(id);
    return { x: at?.x ?? this.num(id, 'X'), y: at?.y ?? this.num(id, 'Y'), ...spriteSize(component.type, props) };
  }

  /** Đặt nhân vật tới (x, y), kẹp trong khung. */
  private place(id: string, x: number, y: number) {
    const component = this.project.design.components.find((c) => c.id === id)!;
    const bounds = this.canvasBounds(component.parent!);
    const size = spriteSize(component.type, this.props.get(id)!);
    const bag = this.props.get(id)!;
    const nx = Math.min(Math.max(x, 0), Math.max(0, bounds.w - size.w));
    const ny = Math.min(Math.max(y, 0), Math.max(0, bounds.h - size.h));
    bag.X = Math.round(nx);
    bag.Y = Math.round(ny);
    this.exact.set(id, { x: nx, y: ny });
  }

  private draw(canvas: string, shape: Shape) {
    this.shapes.set(canvas, pushShape(this.shapes.get(canvas) ?? [], shape));
  }

  /**
   * Em chạm, kéo hay nhấc ngón tay trên một Canvas tại (x, y) (toạ độ trong khung). Chạm vào nhân vật thì gọi `Touched`/`Dragged` của nhân vật (kèm `DragX`, `DragY`), rồi `Touched`/`Dragged`
   * của Canvas (kèm `TouchedX`, `TouchedY`). Đang kéo thì nhân vật hay Canvas lúc bắt đầu chạm giữ nguyên tới khi nhấc tay, dù ngón tay đi ra ngoài nó.
   */
  pointer(canvas: string, kind: 'down' | 'move' | 'up', rawX: number, rawY: number) {
    if (this.stopped || screenOf(this.project.design.components.find((c) => c.id === canvas)!) !== this.current) return;
    if (kind === 'up') {
      this.drag = null;
      return;
    }
    const bounds = this.canvasBounds(canvas);
    const x = Math.round(Math.min(Math.max(rawX, 0), bounds.w));
    const y = Math.round(Math.min(Math.max(rawY, 0), bounds.h));
    let sprite: string | null;
    if (kind === 'down') {
      sprite = hitTest(this.spritesOf(canvas).filter((c) => this.props.get(c.id)?.Visible === true).map((c) => ({ id: c.id, box: this.box(c.id) })), x, y);
      this.drag = { canvas, sprite };
    } else {
      if (!this.drag || this.drag.canvas !== canvas) return;
      sprite = this.drag.sprite;
    }
    const event = kind === 'down' ? 'Touched' : 'Dragged';
    if (sprite) {
      const bag = this.props.get(sprite)!;
      bag.DragX = x;
      bag.DragY = y;
      this.fire(sprite, event);
    }
    const bag = this.props.get(canvas)!;
    bag.TouchedX = x;
    bag.TouchedY = y;
    this.fire(canvas, event);
  }

  /**
   * Một bước thời gian `dtMs` của các nhân vật ở màn hình đang hiện: di chuyển theo tốc độ và hướng, báo chạm cạnh (`EdgeReached`, kèm `Edge`), rồi báo va chạm lúc bắt đầu chồng nhau
   * (`CollidedWith`, kèm `Other`). Chỉ nhân vật bật (`Enabled`) và hiện (`Visible`) mới di chuyển và va chạm. Gọi từ khung hình của trình duyệt; test gọi thẳng với `dtMs` cố định.
   */
  advance(dtMs: number) {
    if (this.stopped || this.errored) return;
    let changed = false;
    const perCanvas: { id: string; box: Box }[][] = [];
    for (const canvas of this.project.design.components.filter((c) => c.type === 'Canvas' && screenOf(c) === this.current)) {
      const bounds = this.canvasBounds(canvas.id);
      const active: { id: string; box: Box }[] = [];
      for (const sprite of this.spritesOf(canvas.id)) {
        const bag = this.props.get(sprite.id)!;
        if (bag.Enabled !== true || bag.Visible !== true) continue;
        const box = this.box(sprite.id);
        const speed = this.num(sprite.id, 'Speed');
        if (speed > 0) {
          const moved = step(box, speed, this.num(sprite.id, 'Heading'), dtMs, bounds);
          if (moved.x !== box.x || moved.y !== box.y) changed = true;
          bag.X = Math.round(moved.x);
          bag.Y = Math.round(moved.y);
          this.exact.set(sprite.id, { x: moved.x, y: moved.y });
          box.x = moved.x;
          box.y = moved.y;
          // Chạm cạnh chỉ được báo khi nhân vật vừa tới cạnh (không báo lại khi đã sát cạnh), nên sự kiện chưa kịp báo ở khung này phải xếp hàng sang khung sau, không bỏ.
          for (const edge of moved.edges) this.edgeQueue.push({ id: sprite.id, edge });
        }
        active.push({ id: sprite.id, box });
      }
      perCanvas.push(active);
    }
    let budget = MAX_FRAME_EVENTS;
    while (this.edgeQueue.length > 0 && budget > 0) {
      const { id, edge } = this.edgeQueue.shift()!;
      // Sự kiện xếp hàng từ màn đã đóng: bỏ, không chạy trình xử lý của màn không còn hiện (mọi đường sự kiện khác đều chỉ chạy ở màn đang hiện).
      const owner = this.project.design.components.find((c) => c.id === id);
      if (!owner || screenOf(owner) !== this.current) continue;
      budget--;
      changed = true;
      this.props.get(id)!.Edge = edge;
      this.fire(id, 'EdgeReached');
    }
    // Va chạm tính RIÊNG từng Canvas: toạ độ của hai khung khác nhau không so với nhau được.
    const now = new Set<string>();
    for (const active of perCanvas) for (const pair of overlappingPairs(active)) now.add(pair);
    const next = new Set<string>();
    for (const pair of now) {
      if (this.touching.has(pair)) {
        next.add(pair);
        continue;
      }
      // Cặp mới báo CẢ HAI nhân vật hoặc không báo gì: không đủ ngân sách cho hai sự kiện thì chưa ghi nhận cặp này, khung hình sau sẽ báo.
      if (budget < 2) continue;
      next.add(pair);
      const [a, b] = pair.split('|');
      for (const [self, other] of [[a, b], [b, a]]) {
        budget--;
        changed = true;
        this.props.get(self)!.Other = other;
        this.fire(self, 'CollidedWith');
      }
    }
    this.touching = next;
    // Chỉ vẽ lại khi có gì đổi: nhân vật đứng yên không bắt trang vẽ lại 60 lần mỗi giây.
    if (changed) this.host.onChange();
  }

  /** Chạy trình xử lý của sự kiện (không có thì thôi). Lỗi hay quá bước dừng riêng sự kiện này và báo qua host. */
  fire(component: string, event: string) {
    if (this.stopped) return;
    // Chỉ lỗi của nhân vật hay Canvas dừng nhân vật; lỗi ở nút, ô gõ, hẹn giờ... chỉ báo lỗi, các nhân vật vẫn chạy.
    const type = typeOf(this.project.design, component);
    this.guard(() => this.dispatch(component, event), type === 'Canvas' || (type !== null && type !== 'Screen' && SPRITES.includes(type)));
  }

  /** Chạy một trình xử lý, rồi làm các lần đổi màn hình nó xin (mỗi lần đổi màn chạy `Initialize` của màn mới, có thể xin tiếp). */
  private dispatch(component: string, event: string) {
    let next: { component: string; event: string } | null = { component, event };
    for (let switches = 0; next; switches++) {
      if (switches > MAX_SCREEN_SWITCHES) throw new RuntimeError('Các màn hình mở nhau quá nhiều lần nên đã dừng.');
      const { component: target, event: name } = next;
      next = null;
      const handler = this.project.blocks.find((block) => block.type === 'event' && block.component === target && block.event === name);
      this.pending = null;
      if (handler && handler.type === 'event') {
        // Ngân sách bước tính cho CẢ chuỗi (sự kiện và các Initialize nối theo), không đặt lại mỗi màn: 20 màn x 5000 bước là hàng chục nghìn bước không nhường luồng.
        if (switches === 0) this.steps = 0;
        this.run(handler.body);
      }
      const request = this.pending as typeof this.pending;
      this.pending = null;
      if (request) next = this.switchScreen(request);
    }
  }

  /** Một sự kiện chỉ xin đổi màn một lần: xin lần hai sẽ thay lần một lặng lẽ (hai "mở màn" liên tiếp chỉ mở cái sau), nên báo lỗi cho em sửa khối. */
  private requestSwitch(request: NonNullable<typeof this.pending>) {
    if (this.pending) throw new RuntimeError('Một sự kiện chỉ đổi màn hình được một lần. Bỏ bớt khối mở hay đóng màn hình.');
    this.pending = request;
  }

  /** Đổi màn hình; trả sự kiện `Initialize` của màn mới để chạy tiếp (null khi không đổi được, vd quay lại ở màn đầu). */
  private switchScreen(request: NonNullable<typeof this.pending>): { component: string; event: string } | null {
    if (request.kind === 'open') {
      if (request.screen === this.current) return null;
      // Mở lại một màn đang nằm bên dưới là quay về nó (bỏ các màn chồng phía trên), không chồng thêm: hai màn có nút mở nhau không đầy ngăn xếp.
      const below = this.stack.lastIndexOf(request.screen);
      if (below >= 0) this.stack.length = below;
      else {
        if (this.stack.length >= MAX_SCREEN_STACK) throw new RuntimeError('Mở quá nhiều màn hình chồng nhau.');
        this.stack.push(this.current);
      }
      this.current = request.screen;
      return { component: this.current, event: 'Initialize' };
    }
    const back = this.stack.pop();
    if (back === undefined) return null;
    this.current = back;
    return null;
  }

  private guard(work: () => void, stopsSprites = false) {
    try {
      work();
    } catch (error) {
      if (stopsSprites) this.errored = true;
      this.host.onError(error instanceof RuntimeError ? error.message : 'Chương trình gặp lỗi.');
    }
    this.host.onChange();
  }

  private tick() {
    if (++this.steps > STEP_LIMIT) throw new RuntimeError('Chương trình chạy quá nhiều bước nên đã dừng. Kiểm tra lại vòng lặp.');
  }

  private run(list: Stmt[]) {
    for (const stmt of list) {
      this.tick();
      switch (stmt.type) {
        case 'set_prop':
          this.setProp(stmt.component, stmt.prop, this.eval(stmt.value));
          break;
        case 'call':
          this.call(stmt.component, stmt.method, (stmt.args ?? []).map((arg) => this.eval(arg)));
          break;
        case 'proc_call':
          this.callProc(stmt.name, stmt.args.map((arg) => own(this.eval(arg))));
          break;
        case 'if':
          this.run(truthy(this.eval(stmt.cond)) ? stmt.then : stmt.else);
          break;
        case 'repeat': {
          const times = Math.min(Math.max(Math.floor(toNumber(this.eval(stmt.times))), 0), STEP_LIMIT);
          for (let i = 0; i < times; i++) this.run(stmt.body);
          break;
        }
        case 'while':
          while (truthy(this.eval(stmt.cond))) {
            this.tick();
            this.run(stmt.body);
          }
          break;
        case 'set_var': {
          const local = this.frames.at(-1);
          const value = own(this.eval(stmt.value));
          if (local?.has(stmt.name)) local.set(stmt.name, value);
          else this.vars.set(stmt.name, value);
          break;
        }
        case 'open_screen':
          if (!screensOf(this.project.design).includes(stmt.screen)) throw new RuntimeError(`Không có màn hình ${stmt.screen}.`);
          this.requestSwitch({ kind: 'open', screen: stmt.screen });
          break;
        case 'close_screen':
          this.requestSwitch({ kind: 'close' });
          break;
        case 'list_add': {
          const list = this.lookup(stmt.name);
          if (!Array.isArray(list)) throw new RuntimeError(`"${stmt.name}" không phải danh sách.`);
          if (list.length >= MAX_LIST) throw new RuntimeError('Danh sách đầy (tối đa 1000 phần tử).');
          list.push(own(this.eval(stmt.item)));
          break;
        }
        default:
          throw new RuntimeError('Lệnh không hỗ trợ.');
      }
    }
  }

  /** Biến theo tên: tham số của thủ tục đang chạy trước, rồi biến toàn cục. */
  private lookup(name: string): Value | undefined {
    const local = this.frames.at(-1);
    return local?.has(name) ? local.get(name) : this.vars.get(name);
  }

  /** Gọi một phương thức của thành phần (đối số đã tính, đúng số lượng nhờ api và `checkBlocks`; ở đây vẫn kiểm để bộ chạy không tin dữ liệu). */
  private call(component: string, method: string, args: Value[]) {
    const type = typeOf(this.project.design, component);
    const arity = type && type !== 'Screen' && Object.hasOwn(COMPONENT_DEFS[type].methods, method) ? COMPONENT_DEFS[type].methods[method] : -1;
    if (arity !== args.length) throw new RuntimeError(`Không gọi được ${component}.${method}.`);
    const text = (index: number) => display(args[index]).slice(0, MAX_SPOKEN);
    switch (`${type}.${method}`) {
      case 'Sound.Play':
        this.host.playSound(component);
        break;
      case 'Sound.Stop':
        this.host.stopSound(component);
        break;
      case 'Notifier.ShowAlert':
        this.host.showAlert(text(0));
        break;
      case 'Notifier.ShowChooseDialog':
        this.host.showChoose(component, text(0), text(1), text(2));
        break;
      case 'TextToSpeech.Speak':
        this.host.speak(text(0));
        break;
      case 'TextToSpeech.Stop':
        this.host.stopSpeaking();
        break;
      case 'Pedometer.Start':
        this.host.sensors?.pedometer('start');
        break;
      case 'Pedometer.Stop':
        this.host.sensors?.pedometer('stop');
        break;
      case 'Pedometer.Reset':
        this.props.get(component)!.SimpleSteps = 0;
        this.host.sensors?.pedometer('reset');
        this.host.onChange();
        break;
      case 'BarcodeScanner.DoScan':
        this.host.sensors?.scan(component);
        break;
      case 'SpeechRecognizer.GetText':
        this.host.sensors?.listen(component);
        break;
      case 'Translator.Translate': {
        // Câu và ngôn ngữ đích do app của em tính ra: api lọc lại chữ (trẻ em), kiểm trần và ngôn ngữ; ở đây chỉ chặn chữ rỗng cho đỡ một lượt gọi.
        const source = text(0).trim();
        if (source === '') throw new RuntimeError('Chưa có chữ để dịch.');
        if (!this.host.translate) throw new RuntimeError('Khối dịch chưa dùng được ở đây.');
        this.host.translate(component, source, display(args[1]).trim().slice(0, 16));
        break;
      }
      case 'Canvas.Clear':
        this.shapes.delete(component);
        break;
      case 'Canvas.DrawPoint':
        this.draw(component, { kind: 'point', x: coord(args[0]), y: coord(args[1]), color: this.paint(component), width: this.num(component, 'LineWidth', 3) });
        break;
      case 'Canvas.DrawLine':
        this.draw(component, { kind: 'line', x1: coord(args[0]), y1: coord(args[1]), x2: coord(args[2]), y2: coord(args[3]), color: this.paint(component), width: this.num(component, 'LineWidth', 3) });
        break;
      case 'Canvas.DrawCircle':
        this.draw(component, { kind: 'circle', x: coord(args[0]), y: coord(args[1]), r: Math.min(Math.max(coord(args[2]), 0), 1000), color: this.paint(component), width: this.num(component, 'LineWidth', 3) });
        break;
      case 'ImageSprite.MoveTo':
      case 'Ball.MoveTo':
        this.place(component, coord(args[0]), coord(args[1]));
        break;
      case 'ImageSprite.Bounce':
      case 'Ball.Bounce':
        this.props.get(component)!.Heading = bounce(this.num(component, 'Heading'), display(args[0]));
        break;
      case 'TinyDB.StoreValue':
        this.report(this.data.set(component, text(0), args[1]));
        break;
      case 'TinyDB.ClearTag':
        this.report(this.data.remove(component, text(0)));
        break;
      case 'TinyDB.ClearAll':
        this.report(this.data.clear(component));
        break;
      default:
        throw new RuntimeError(`Không gọi được ${component}.${method}.`);
    }
  }

  private paint(canvas: string): string {
    const color = this.props.get(canvas)?.PaintColor;
    return typeof color === 'string' ? color : '#2563eb';
  }

  private get data(): TinyDb {
    return (this.host.data ??= new TinyDb(memoryBackend()));
  }

  private report(error: string | null) {
    if (error) throw new RuntimeError(error);
  }

  private callProc(name: string, args: Value[]) {
    const def = this.project.blocks.find((block) => block.type === 'proc_def' && block.name === name);
    if (!def || def.type !== 'proc_def') throw new RuntimeError(`Không có thủ tục "${name}".`);
    if (def.params.length !== args.length) throw new RuntimeError(`Thủ tục "${name}" cần ${def.params.length} giá trị.`);
    if (this.frames.length >= MAX_CALL_DEPTH) throw new RuntimeError('Thủ tục gọi nhau quá sâu nên đã dừng. Kiểm tra thủ tục có tự gọi mãi không.');
    this.frames.push(new Map(def.params.map((param, i) => [param, args[i]])));
    try {
      this.run(def.body);
    } finally {
      this.frames.pop();
    }
  }

  private setProp(component: string, prop: string, value: Value) {
    const type = typeOf(this.project.design, component);
    const def = type && type !== 'Screen' ? COMPONENT_DEFS[type].props.find((p) => p.name === prop) : undefined;
    if (!def || !def.writable) throw new RuntimeError(`Không đặt được ${component}.${prop}.`);
    const bag = this.props.get(component)!;
    switch (def.kind) {
      case 'text':
        bag[prop] = display(value).slice(0, 500);
        break;
      case 'bool':
        bag[prop] = truthy(value);
        break;
      case 'int': {
        const n = Math.round(toNumber(value));
        let low = def.min ?? n;
        let high = def.max ?? n;
        if (type === 'Slider' && prop === 'Value') {
          // Giá trị luôn nằm giữa hai đầu của thanh (Min lớn hơn Max thì coi như đảo đầu).
          const a = Number(bag.Min ?? 0);
          const b = Number(bag.Max ?? 100);
          low = Math.min(a, b);
          high = Math.max(a, b);
        }
        if (prop === 'Heading') {
          bag[prop] = normalizeHeading(n);
          break;
        }
        if ((type === 'ImageSprite' || type === 'Ball') && (prop === 'X' || prop === 'Y')) {
          // Vị trí luôn nằm trong khung của nhân vật.
          const at = this.exact.get(component);
          this.place(component, prop === 'X' ? n : at?.x ?? this.num(component, 'X'), prop === 'Y' ? n : at?.y ?? this.num(component, 'Y'));
          break;
        }
        bag[prop] = Math.min(high, Math.max(low, n));
        break;
      }
      case 'color':
        bag[prop] = typeof value === 'string' && /^#[0-9a-fA-F]{6}$/.test(value) ? value.toLowerCase() : bag[prop];
        break;
      default:
        // Ảnh và âm thanh chỉ đổi được sang media của bài, không nhận chữ tuỳ ý.
        if (typeof value === 'string' && (value === '' || this.media.has(value))) bag[prop] = value;
    }
    this.host.onChange();
  }

  private eval(expr: Expr): Value {
    this.tick();
    switch (expr.type) {
      case 'num':
      case 'text':
      case 'bool':
        return expr.value;
      case 'get_prop':
        return this.get(expr.component, expr.prop);
      case 'get_var':
        return this.lookup(expr.name) ?? 0;
      case 'math': {
        const a = toNumber(this.eval(expr.a));
        const b = toNumber(this.eval(expr.b));
        if ((expr.op === '/' || expr.op === '%') && b === 0) throw new RuntimeError('Không chia được cho 0.');
        return expr.op === '+' ? a + b : expr.op === '-' ? a - b : expr.op === '*' ? a * b : expr.op === '/' ? a / b : a % b;
      }
      case 'compare': {
        const a = this.eval(expr.a);
        const b = this.eval(expr.b);
        // Hai vế đều biểu diễn được là số (kể cả chữ em gõ vào ô nhập, như "100") thì so như số; còn lại so chữ.
        const na = asNumber(a);
        const nb = asNumber(b);
        const numeric = na !== null && nb !== null;
        const x = numeric ? na : display(a);
        const y = numeric ? nb : display(b);
        return expr.op === '==' ? x === y : expr.op === '!=' ? x !== y : expr.op === '<' ? x < y : expr.op === '<=' ? x <= y : expr.op === '>' ? x > y : x >= y;
      }
      case 'logic': {
        const a = truthy(this.eval(expr.a));
        return expr.op === 'and' ? a && truthy(this.eval(expr.b)) : a || truthy(this.eval(expr.b));
      }
      case 'not':
        return !truthy(this.eval(expr.a));
      case 'text_length':
        return display(this.eval(expr.a)).length;
      case 'list_length': {
        const list = this.eval(expr.a);
        return Array.isArray(list) ? list.length : 0;
      }
      case 'join':
        return expr.parts.map((part) => display(this.eval(part))).join('').slice(0, 500);
      case 'random_int': {
        const from = Math.floor(toNumber(this.eval(expr.from)));
        const to = Math.floor(toNumber(this.eval(expr.to)));
        const low = Math.min(from, to);
        return low + Math.floor(Math.random() * (Math.abs(to - from) + 1));
      }
      case 'list_create':
        return own(expr.items.map((item) => this.eval(item)));
      case 'list_get': {
        const list = this.lookup(expr.name);
        const index = Math.floor(toNumber(this.eval(expr.index)));
        if (!Array.isArray(list) || index < 1 || index > list.length) throw new RuntimeError(`Không có phần tử ${index} trong "${expr.name}".`);
        return list[index - 1];
      }
      case 'db_get': {
        if (typeOf(this.project.design, expr.component) !== 'TinyDB') throw new RuntimeError(`${expr.component} không phải TinyDB.`);
        const tag = display(this.eval(expr.tag));
        const fallback = this.eval(expr.fallback);
        return this.data.get(expr.component, tag) ?? fallback;
      }
      default:
        throw new RuntimeError('Khối không hỗ trợ.');
    }
  }
}

/** Số của một giá trị nếu nó biểu diễn được là số hữu hạn (số, hay chữ như "100" và "7.0"), không thì null. Không ép đúng/sai hay danh sách. */
function asNumber(value: Value): number | null {
  if (typeof value === 'number') return Number.isFinite(value) ? value : null;
  if (typeof value === 'string' && value.trim() !== '') {
    const n = Number(value.trim());
    return Number.isFinite(n) ? n : null;
  }
  return null;
}

/** Toạ độ từ khối: số hữu hạn, kẹp trong khoảng hợp lý (khối ngoài khung vẫn vẽ được nhưng không quá xa). */
function coord(value: Value | undefined): number {
  return Math.min(Math.max(toNumber(value ?? 0), -10_000), 10_000);
}

/** Bản sao sâu của giá trị để lưu vào biến hay danh sách (không chia sẻ tham chiếu: tránh vòng và danh sách bung theo cấp số nhân). Quá lớn hay lồng quá sâu là lỗi dễ hiểu. */
function own(value: Value): Value {
  let nodes = 0;
  const copy = (v: Value, depth: number): Value => {
    if (!Array.isArray(v)) return v;
    if (depth > MAX_DEPTH) throw new RuntimeError('Danh sách lồng nhau quá sâu.');
    return v.map((item) => {
      if (++nodes > MAX_NODES) throw new RuntimeError('Danh sách quá lớn.');
      return copy(item, depth + 1);
    });
  };
  return copy(value, 0);
}

function truthy(value: Value): boolean {
  return value === true || (typeof value === 'number' && value !== 0) || (typeof value === 'string' && value !== '' && value !== 'false') || (Array.isArray(value) && value.length > 0);
}

function toNumber(value: Value): number {
  if (typeof value === 'number') return Number.isFinite(value) ? value : 0;
  if (typeof value === 'boolean') return value ? 1 : 0;
  if (typeof value === 'string') {
    const n = Number(value.trim());
    return value.trim() !== '' && Number.isFinite(n) ? n : 0;
  }
  return 0;
}

/** Chữ hiển thị của một giá trị: số nguyên không có ".0", danh sách nối bằng dấu phẩy. */
export function display(value: Value): string {
  if (typeof value === 'string') return value;
  if (typeof value === 'number') return Number.isInteger(value) ? String(value) : String(Math.round(value * 1e6) / 1e6);
  if (typeof value === 'boolean') return value ? 'đúng' : 'sai';
  return value.map(display).join(', ');
}
