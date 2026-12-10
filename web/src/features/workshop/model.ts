/**
 * Mô hình dự án Xưởng App (B28, U20). Hình dạng JSON GIỐNG HỆT `AppProjects.java` ở api (api kiểm chặt và chuẩn hoá lại; đổi luật ở đó thì sửa cả đây):
 * `design` là danh sách phẳng thành phần (thứ tự là thứ tự hiện, `parent` là khối xếp ngang hay dọc chứa nó, `screen` là màn hình chứa nó) cùng `screens` (tên các màn hình, Nhóm 10 A1;
 * thiếu thì chỉ có `Screen1`), `blocks` là các khối cấp cao (`declare` biến toàn cục và
 * `event` trình xử lý) với cây lệnh bên trong. Không có khối gọi mạng hay chạy mã.
 */
export type ComponentType =
  | 'Button'
  | 'Label'
  | 'Image'
  | 'TextBox'
  | 'HorizontalArrangement'
  | 'VerticalArrangement'
  | 'Sound'
  | 'Timer'
  | 'ShakeSensor'
  | 'Slider'
  | 'CheckBox'
  | 'Notifier'
  | 'TextToSpeech'
  | 'TinyDB'
  | 'Canvas'
  | 'ImageSprite'
  | 'Ball'
  | 'AccelerometerSensor'
  | 'OrientationSensor'
  | 'Pedometer'
  | 'LocationSensor'
  | 'BarcodeScanner'
  | 'SpeechRecognizer'
  | 'Translator';
export type PropValue = string | number | boolean;
export type PropKind = 'text' | 'bool' | 'int' | 'color' | 'image' | 'audio';

/** `runtime`: thuộc tính chỉ có khi chạy (khối đọc được, Designer không cho chỉnh, không lưu trong thiết kế). */
export type PropDef = { name: string; kind: PropKind; min?: number; max?: number; writable: boolean; initial: PropValue; runtime?: boolean };

/** `methods`: tên phương thức sang SỐ ĐỐI SỐ (đúng số này). */
export type ComponentDef = { props: PropDef[]; container: boolean; hidden: boolean; events: string[]; methods: Record<string, number> };

const prop = (name: string, kind: PropKind, initial: PropValue, writable = true, min?: number, max?: number, runtime?: boolean): PropDef => ({ name, kind, initial, writable, min, max, runtime });
const NO_METHODS: Record<string, number> = {};

/** Thuộc tính chung của nhân vật: vị trí từ góc trên trái của khung, tốc độ (điểm ảnh mỗi giây), hướng (độ, 0 sang phải, 90 lên). DragX, DragY, Edge, Other chỉ có khi chạy (đọc trong trình xử lý sự kiện). */
const SPRITE_PROPS: PropDef[] = [
  prop('X', 'int', 20, true, 0, 300),
  prop('Y', 'int', 20, true, 0, 400),
  prop('Speed', 'int', 0, true, 0, 400),
  prop('Heading', 'int', 0, true, 0, 359),
  prop('Visible', 'bool', true),
  prop('Enabled', 'bool', true),
  prop('DragX', 'int', 0, false, -1000, 1000, true),
  prop('DragY', 'int', 0, false, -1000, 1000, true),
  prop('Edge', 'text', '', false, 0, 10, true),
  prop('Other', 'text', '', false, 0, 25, true),
];
const SPRITE_EVENTS = ['Touched', 'Dragged', 'CollidedWith', 'EdgeReached'];
/** MoveTo(x, y); Bounce(cạnh) bật lại khi chạm cạnh (tên cạnh: left, right, top, bottom). */
const SPRITE_METHODS: Record<string, number> = { MoveTo: 2, Bounce: 1 };

/** Bảng thành phần, thuộc tính (kiểu, khoảng), sự kiện và phương thức. Trùng `AppProjects.PROPS`, `EVENTS`, `METHODS`. */
export const COMPONENT_DEFS: Record<ComponentType, ComponentDef> = {
  Button: { props: [prop('Text', 'text', 'Nút'), prop('Enabled', 'bool', true), prop('BackgroundColor', 'color', '#2563eb')], container: false, hidden: false, events: ['Click'], methods: NO_METHODS },
  Label: { props: [prop('Text', 'text', 'Nhãn'), prop('FontSize', 'int', 18, true, 8, 48), prop('TextColor', 'color', '#111827')], container: false, hidden: false, events: [], methods: NO_METHODS },
  Image: { props: [prop('Picture', 'image', ''), prop('Width', 'int', 120, false, 10, 400), prop('Height', 'int', 120, false, 10, 400)], container: false, hidden: false, events: [], methods: NO_METHODS },
  TextBox: { props: [prop('Text', 'text', ''), prop('Hint', 'text', 'Gõ vào đây', true, 0, 100)], container: false, hidden: false, events: ['TextChanged'], methods: NO_METHODS },
  HorizontalArrangement: { props: [], container: true, hidden: false, events: [], methods: NO_METHODS },
  VerticalArrangement: { props: [], container: true, hidden: false, events: [], methods: NO_METHODS },
  Sound: { props: [prop('Source', 'audio', '')], container: false, hidden: true, events: [], methods: { Play: 0, Stop: 0 } },
  Timer: { props: [prop('Interval', 'int', 1000, true, 100, 60_000), prop('Enabled', 'bool', true)], container: false, hidden: true, events: ['Tick'], methods: NO_METHODS },
  ShakeSensor: { props: [prop('Enabled', 'bool', true)], container: false, hidden: true, events: ['Shaking'], methods: NO_METHODS },
  // Slider: Min và Max đặt lúc thiết kế; khi chạy Value luôn nằm giữa hai đầu.
  Slider: { props: [prop('Min', 'int', 0, false, -1000, 1000), prop('Max', 'int', 100, false, -1000, 1000), prop('Value', 'int', 50, true, -1000, 1000)], container: false, hidden: false, events: ['ValueChanged'], methods: NO_METHODS },
  CheckBox: { props: [prop('Text', 'text', 'Ô chọn'), prop('Checked', 'bool', false)], container: false, hidden: false, events: ['Changed'], methods: NO_METHODS },
  Notifier: { props: [prop('Choice', 'text', '', false, 0, 500, true)], container: false, hidden: true, events: ['AfterChoosing'], methods: { ShowAlert: 1, ShowChooseDialog: 3 } },
  TextToSpeech: { props: [], container: false, hidden: true, events: [], methods: { Speak: 1, Stop: 0 } },
  // Canvas (A4): khung vẽ và sân chơi của nhân vật. Kích thước đặt lúc thiết kế; chạm vào khung ghi TouchedX, TouchedY (chỉ khi chạy) rồi gọi Touched (hay Dragged khi kéo).
  Canvas: { props: [prop('Width', 'int', 280, false, 100, 300), prop('Height', 'int', 240, false, 100, 400), prop('BackgroundColor', 'color', '#ffffff'), prop('PaintColor', 'color', '#2563eb'), prop('LineWidth', 'int', 3, true, 1, 20), prop('TouchedX', 'int', 0, false, -1000, 1000, true), prop('TouchedY', 'int', 0, false, -1000, 1000, true)], container: true, hidden: false, events: ['Touched', 'Dragged'], methods: { Clear: 0, DrawPoint: 2, DrawLine: 4, DrawCircle: 3 } },
  ImageSprite: { props: [prop('Picture', 'image', ''), prop('Width', 'int', 50, false, 10, 200), prop('Height', 'int', 50, false, 10, 200), ...SPRITE_PROPS], container: false, hidden: false, events: SPRITE_EVENTS, methods: SPRITE_METHODS },
  Ball: { props: [prop('PaintColor', 'color', '#ef4444'), prop('Radius', 'int', 12, false, 2, 60), ...SPRITE_PROPS], container: false, hidden: false, events: SPRITE_EVENTS, methods: SPRITE_METHODS },
  // TinyDB: lưu khoá-giá trị ở máy em (localStorage, tách theo dự án hay theo app đã cài). Ghi bằng phương thức, ĐỌC bằng khối giá trị `db_get`.
  TinyDB: { props: [], container: false, hidden: true, events: [], methods: { StoreValue: 2, ClearTag: 1, ClearAll: 0 } },
  // Cảm biến (K9a, Nhóm 11): giá trị chỉ có khi chạy và chạy ở máy em, không lưu trong thiết kế, không gửi về server. Máy thật cần phụ huynh bật cảm biến (PIN); máy tính dùng bảng giả lập.
  AccelerometerSensor: { props: [prop('Enabled', 'bool', true), prop('XAccel', 'int', 0, false, -100, 100, true), prop('YAccel', 'int', 0, false, -100, 100, true), prop('ZAccel', 'int', 0, false, -100, 100, true)], container: false, hidden: true, events: ['AccelerationChanged'], methods: NO_METHODS },
  OrientationSensor: { props: [prop('Enabled', 'bool', true), prop('Azimuth', 'int', 0, false, 0, 360, true), prop('Pitch', 'int', 0, false, -180, 180, true), prop('Roll', 'int', 0, false, -180, 180, true)], container: false, hidden: true, events: ['OrientationChanged'], methods: NO_METHODS },
  Pedometer: { props: [prop('SimpleSteps', 'int', 0, false, 0, 1_000_000, true)], container: false, hidden: true, events: [], methods: { Start: 0, Stop: 0, Reset: 0 } },
  LocationSensor: { props: [prop('Enabled', 'bool', true), prop('Latitude', 'int', 0, false, -90, 90, true), prop('Longitude', 'int', 0, false, -180, 180, true)], container: false, hidden: true, events: ['LocationChanged'], methods: NO_METHODS },
  BarcodeScanner: { props: [prop('Result', 'text', '', false, 0, 500, true)], container: false, hidden: true, events: ['AfterScan'], methods: { DoScan: 0 } },
  SpeechRecognizer: { props: [prop('Result', 'text', '', false, 0, 500, true)], container: false, hidden: true, events: ['AfterGettingText'], methods: { GetText: 0 } },
  // Translator (K9): dịch một câu qua api (`POST /api/student/stage/translate`, ai-service); kết quả chỉ có khi chạy, không lưu trong thiết kế. KHÔNG thuộc SENSOR_TYPES (không chạm cảm biến nào): cần phụ huynh cho dùng AI, api kiểm.
  Translator: { props: [prop('Result', 'text', '', false, 0, 500, true)], container: false, hidden: true, events: ['AfterTranslate'], methods: { Translate: 2 } },
};
export const COMPONENT_TYPES = Object.keys(COMPONENT_DEFS) as ComponentType[];
/** Nhân vật trên khung vẽ: CHỈ nằm trong một `Canvas` (và `Canvas` chỉ chứa chúng). Trùng `AppProjects.SPRITES`. */
export const SPRITES: readonly ComponentType[] = ['ImageSprite', 'Ball'];
export const MAX_SPRITES_PER_CANVAS = 20;
/** Thành phần cần cảm biến thật của máy: phụ huynh phải bật (cài đặt `sensorsEnabled`). Trùng `AppProjects.SENSORS`. */
export const SENSOR_TYPES: readonly ComponentType[] = ['AccelerometerSensor', 'OrientationSensor', 'Pedometer', 'LocationSensor', 'BarcodeScanner', 'SpeechRecognizer'];
/** Dự án có dùng cảm biến của K9a (`ShakeSensor` có từ trước, không tính). */
export const usesSensors = (components: readonly { type: ComponentType }[]): boolean => components.some((component) => SENSOR_TYPES.includes(component.type));
export const SCREEN = 'Screen1';

export type Component = { id: string; type: ComponentType; parent: string | null; props: Record<string, PropValue>; screen?: string };
export type Design = { components: Component[]; screens?: string[] };

export const MAX_SCREENS = 5;

/** Các màn hình của dự án (dự án cũ chưa có `screens` là một màn `Screen1`). */
export function screensOf(design: Design): string[] {
  return design.screens && design.screens.length > 0 ? design.screens : [SCREEN];
}

/** Giá trị thanh trượt nằm giữa hai đầu (Min lớn hơn Max thì coi như đảo đầu); giá trị không phải số về đầu dưới. Dùng chung cho Designer (lúc lưu thiết kế) và bộ chạy. */
export function clampSlider(min: unknown, max: unknown, value: unknown): number {
  const a = Number(min);
  const b = Number(max);
  const low = Math.min(a, b);
  const high = Math.max(a, b);
  const n = Number(value);
  return Number.isNaN(n) ? low : Math.min(Math.max(n, low), high);
}

/** Màn hình chứa thành phần (thiếu là `Screen1`). */
export function screenOf(component: Component): string {
  return component.screen ?? SCREEN;
}

/** Bản thiết kế chỉ gồm thành phần của một màn hình: để vẽ và dựng cây của màn đó. */
export function screenDesign(design: Design, screen: string): Design {
  return { screens: design.screens, components: design.components.filter((component) => screenOf(component) === screen) };
}

export type Expr =
  | { type: 'num'; value: number }
  | { type: 'text'; value: string }
  | { type: 'bool'; value: boolean }
  | { type: 'get_prop'; component: string; prop: string }
  | { type: 'get_var'; name: string }
  | { type: 'math'; op: '+' | '-' | '*' | '/' | '%'; a: Expr; b: Expr }
  | { type: 'compare'; op: '==' | '!=' | '<' | '<=' | '>' | '>='; a: Expr; b: Expr }
  | { type: 'logic'; op: 'and' | 'or'; a: Expr; b: Expr }
  | { type: 'not'; a: Expr }
  | { type: 'text_length'; a: Expr }
  | { type: 'list_length'; a: Expr }
  | { type: 'join'; parts: Expr[] }
  | { type: 'random_int'; from: Expr; to: Expr }
  | { type: 'list_create'; items: Expr[] }
  | { type: 'list_get'; name: string; index: Expr }
  | { type: 'db_get'; component: string; tag: Expr; fallback: Expr };

export type Stmt =
  | { type: 'set_prop'; component: string; prop: string; value: Expr }
  | { type: 'call'; component: string; method: string; args?: Expr[] }
  | { type: 'proc_call'; name: string; args: Expr[] }
  | { type: 'if'; cond: Expr; then: Stmt[]; else: Stmt[] }
  | { type: 'repeat'; times: Expr; body: Stmt[] }
  | { type: 'while'; cond: Expr; body: Stmt[] }
  | { type: 'set_var'; name: string; value: Expr }
  | { type: 'list_add'; name: string; item: Expr }
  | { type: 'open_screen'; screen: string }
  | { type: 'close_screen' };

export type TopBlock =
  | { type: 'declare'; name: string; value: Expr }
  | { type: 'proc_def'; name: string; params: string[]; body: Stmt[] }
  | { type: 'event'; component: string; event: string; body: Stmt[] };

/** Thủ tục tối đa và tham số tối đa mỗi thủ tục (trùng `AppProjects.MAX_PROCS`, `MAX_PARAMS`). */
export const MAX_PROCS = 10;
export const MAX_PARAMS = 3;
export type Project = { design: Design; blocks: TopBlock[] };

export const EMPTY_PROJECT: Project = { design: { components: [] }, blocks: [] };

/** Loại của thành phần (hoặc `Screen` cho Screen1); null nếu không có. */
export function typeOf(design: Design, id: string): ComponentType | 'Screen' | null {
  if (screensOf(design).includes(id)) return 'Screen';
  return design.components.find((component) => component.id === id)?.type ?? null;
}

export function eventsFor(type: ComponentType | 'Screen'): string[] {
  return type === 'Screen' ? ['Initialize'] : COMPONENT_DEFS[type].events;
}

/** Mọi cặp (thành phần, sự kiện) có thể có trình xử lý. */
export function eventTargets(design: Design): { component: string; event: string }[] {
  const out = screensOf(design).map((screen) => ({ component: screen, event: 'Initialize' }));
  for (const component of design.components) for (const event of COMPONENT_DEFS[component.type].events) out.push({ component: component.id, event });
  return out;
}

export function initialProps(type: ComponentType): Record<string, PropValue> {
  return Object.fromEntries(COMPONENT_DEFS[type].props.filter((def) => !def.runtime).map((def) => [def.name, def.initial]).filter(([, value]) => value !== ''));
}

/** Tên mới theo kiểu App Inventor: Button1, Button2... không trùng tên nào. */
export function newId(design: Design, type: ComponentType): string {
  const taken = new Set(design.components.map((component) => component.id));
  for (let n = 1; ; n++) if (!taken.has(`${type}${n}`)) return `${type}${n}`;
}

export const MAX_COMPONENTS = 100;
export const MAX_BLOCKS = 500;

/** Thêm một thành phần vào `parent` (null là màn hình); thành phần ẩn luôn ở gốc. Trả dự án mới và id thành phần mới (null nếu đầy). */
export function addComponent(project: Project, type: ComponentType, parent: string | null, screen: string = SCREEN): { project: Project; id: string | null } {
  if (project.design.components.length >= MAX_COMPONENTS || !screensOf(project.design).includes(screen)) return { project, id: null };
  const id = newId(project.design, type);
  // Nhân vật chỉ vào được Canvas, thành phần khác không vào được Canvas.
  const sprite = SPRITES.includes(type);
  const inside = parent !== null && !COMPONENT_DEFS[type].hidden && project.design.components.some((c) => c.id === parent && COMPONENT_DEFS[c.type].container && screenOf(c) === screen && (c.type === 'Canvas') === sprite);
  if (sprite && (!inside || project.design.components.filter((c) => c.parent === parent).length >= MAX_SPRITES_PER_CANVAS)) return { project, id: null };
  const component: Component = { id, type, parent: inside ? parent : null, props: initialProps(type), screen };
  // Thành phần con đặt ngay sau thành phần cha và các con của nó, để thứ tự phẳng vẫn "cha trước con".
  const components = [...project.design.components];
  if (inside) {
    let last = components.findIndex((c) => c.id === parent);
    for (let i = last + 1; i < components.length; i++) if (isInside(components, components[i].id, parent as string)) last = i;
    components.splice(last + 1, 0, component);
  } else {
    components.push(component);
  }
  return { project: { ...project, design: { ...project.design, components } }, id };
}

/** Nơi một thành phần mới được đặt khi em bấm nút trong bảng thành phần: trong khối xếp (hay Canvas, với nhân vật) đang chọn, hoặc cùng chỗ với thành phần đang chọn. Nhân vật không có Canvas nào trên màn thì trả null (không thêm được). */
export function parentFor(design: Design, type: ComponentType, selected: Component | undefined, screen: string): string | null {
  const onScreen = design.components.filter((c) => screenOf(c) === screen);
  const container = selected && COMPONENT_DEFS[selected.type].container ? selected : undefined;
  if (SPRITES.includes(type)) {
    const canvas = container?.type === 'Canvas' ? container : onScreen.find((c) => c.id === selected?.parent && c.type === 'Canvas') ?? onScreen.find((c) => c.type === 'Canvas');
    return canvas?.id ?? null;
  }
  // Thành phần thường: vào khối xếp đang chọn, không vào Canvas (thì ra ngoài, cùng chỗ với Canvas).
  const into = container ? container.id : selected?.parent ?? null;
  const parent = onScreen.find((c) => c.id === into);
  return parent?.type === 'Canvas' ? parent.parent : into;
}

function isInside(components: Component[], id: string, ancestor: string): boolean {
  const byId = new Map(components.map((c) => [c.id, c]));
  for (let at = byId.get(id)?.parent; at; at = byId.get(at)?.parent) if (at === ancestor) return true;
  return false;
}

/** Xoá thành phần cùng các con và mọi khối nhắc tới chúng (trình xử lý của chúng, lệnh đặt hay gọi chúng, khối đọc thuộc tính của chúng). */
export function removeComponent(project: Project, id: string): Project {
  const gone = new Set(project.design.components.filter((c) => c.id === id || isInside(project.design.components, c.id, id)).map((c) => c.id));
  const components = project.design.components.filter((c) => !gone.has(c.id));
  const blocks: TopBlock[] = [];
  for (const block of project.blocks) {
    if (block.type === 'event') {
      if (gone.has(block.component)) continue;
      blocks.push({ ...block, body: scrubStmts(block.body, gone) });
    } else if (block.type === 'proc_def') {
      blocks.push({ ...block, body: scrubStmts(block.body, gone) });
    } else {
      blocks.push({ ...block, value: refsGone(block.value, gone) ? { type: 'num', value: 0 } : block.value });
    }
  }
  return { design: { ...project.design, components }, blocks };
}

/** Thêm một màn hình (tên nhỏ nhất còn trống trong Screen1–Screen9, bỏ qua tên đã có thành phần dùng: dự án cũ có thể có thành phần tên `Screen2`). Trả null id nếu đã đủ {@link MAX_SCREENS} hay hết tên. */
export function addScreen(project: Project): { project: Project; id: string | null } {
  const screens = screensOf(project.design);
  if (screens.length >= MAX_SCREENS) return { project, id: null };
  const used = new Set([...screens, ...project.design.components.map((component) => component.id)]);
  let n = 1;
  while (n <= 9 && used.has(`Screen${n}`)) n++;
  if (n > 9) return { project, id: null };
  const id = `Screen${n}`;
  return { project: { ...project, design: { ...project.design, screens: [...screens, id] } }, id };
}

/** Xoá một màn hình (không xoá được Screen1) cùng thành phần của nó, mọi khối nhắc tới các thành phần đó, trình xử lý của màn, và lệnh "mở màn hình" trỏ vào nó. */
export function removeScreen(project: Project, id: string): Project {
  const screens = screensOf(project.design);
  if (id === SCREEN || !screens.includes(id)) return project;
  let next: Project = project;
  for (const component of project.design.components) if (screenOf(component) === id && next.design.components.some((c) => c.id === component.id)) next = removeComponent(next, component.id);
  const blocks = next.blocks.flatMap((block): TopBlock[] => {
    if (block.type === 'event') return block.component === id ? [] : [{ ...block, body: dropOpens(block.body, id) }];
    if (block.type === 'proc_def') return [{ ...block, body: dropOpens(block.body, id) }];
    return [block];
  });
  return { design: { ...next.design, screens: screens.filter((screen) => screen !== id) }, blocks };
}

/** Bỏ mọi lệnh `open_screen` trỏ vào màn đã xoá (kể cả trong khối lồng). */
function dropOpens(list: Stmt[], screen: string): Stmt[] {
  const out: Stmt[] = [];
  for (const stmt of list) {
    switch (stmt.type) {
      case 'open_screen':
        if (stmt.screen !== screen) out.push(stmt);
        break;
      case 'if':
        out.push({ ...stmt, then: dropOpens(stmt.then, screen), else: dropOpens(stmt.else, screen) });
        break;
      case 'repeat':
      case 'while':
        out.push({ ...stmt, body: dropOpens(stmt.body, screen) });
        break;
      default:
        out.push(stmt);
    }
  }
  return out;
}

function refsGone(expr: Expr, gone: Set<string>): boolean {
  switch (expr.type) {
    case 'get_prop':
      return gone.has(expr.component);
    case 'math':
    case 'compare':
    case 'logic':
      return refsGone(expr.a, gone) || refsGone(expr.b, gone);
    case 'not':
    case 'text_length':
    case 'list_length':
      return refsGone(expr.a, gone);
    case 'join':
      return expr.parts.some((part) => refsGone(part, gone));
    case 'random_int':
      return refsGone(expr.from, gone) || refsGone(expr.to, gone);
    case 'list_create':
      return expr.items.some((item) => refsGone(item, gone));
    case 'list_get':
      return refsGone(expr.index, gone);
    case 'db_get':
      return gone.has(expr.component) || refsGone(expr.tag, gone) || refsGone(expr.fallback, gone);
    default:
      return false;
  }
}

function scrubStmts(list: Stmt[], gone: Set<string>): Stmt[] {
  const out: Stmt[] = [];
  for (const stmt of list) {
    switch (stmt.type) {
      case 'set_prop':
        if (!gone.has(stmt.component) && !refsGone(stmt.value, gone)) out.push(stmt);
        break;
      case 'call':
        if (!gone.has(stmt.component) && !(stmt.args ?? []).some((arg) => refsGone(arg, gone))) out.push(stmt);
        break;
      case 'proc_call':
        if (!stmt.args.some((arg) => refsGone(arg, gone))) out.push(stmt);
        break;
      case 'if':
        if (!refsGone(stmt.cond, gone)) out.push({ ...stmt, then: scrubStmts(stmt.then, gone), else: scrubStmts(stmt.else, gone) });
        break;
      case 'repeat':
        if (!refsGone(stmt.times, gone)) out.push({ ...stmt, body: scrubStmts(stmt.body, gone) });
        break;
      case 'while':
        if (!refsGone(stmt.cond, gone)) out.push({ ...stmt, body: scrubStmts(stmt.body, gone) });
        break;
      case 'set_var':
        if (!refsGone(stmt.value, gone)) out.push(stmt);
        break;
      case 'list_add':
        if (!refsGone(stmt.item, gone)) out.push(stmt);
        break;
      case 'open_screen':
      case 'close_screen':
        out.push(stmt);
        break;
    }
  }
  return out;
}

/** Đổi tên thành phần và mọi chỗ khối nhắc tới nó. Trả null nếu tên mới không hợp lệ hay đã có. */
export function renameComponent(project: Project, from: string, to: string): Project | null {
  if (!/^[A-Za-z][A-Za-z0-9]{0,24}$/.test(to) || screensOf(project.design).includes(to) || project.design.components.some((c) => c.id === to)) return null;
  const swap = (name: string) => (name === from ? to : name);
  const expr = (e: Expr): Expr => {
    switch (e.type) {
      case 'get_prop':
        return { ...e, component: swap(e.component) };
      case 'math':
      case 'compare':
      case 'logic':
        return { ...e, a: expr(e.a), b: expr(e.b) };
      case 'not':
      case 'text_length':
      case 'list_length':
        return { ...e, a: expr(e.a) };
      case 'join':
        return { ...e, parts: e.parts.map(expr) };
      case 'random_int':
        return { ...e, from: expr(e.from), to: expr(e.to) };
      case 'list_create':
        return { ...e, items: e.items.map(expr) };
      case 'list_get':
        return { ...e, index: expr(e.index) };
      case 'db_get':
        return { ...e, component: swap(e.component), tag: expr(e.tag), fallback: expr(e.fallback) };
      default:
        return e;
    }
  };
  const stmts = (list: Stmt[]): Stmt[] =>
    list.map((s): Stmt => {
      switch (s.type) {
        case 'set_prop':
          return { ...s, component: swap(s.component), value: expr(s.value) };
        case 'call':
          return { ...s, component: swap(s.component), ...(s.args ? { args: s.args.map(expr) } : {}) };
        case 'proc_call':
          return { ...s, args: s.args.map(expr) };
        case 'if':
          return { ...s, cond: expr(s.cond), then: stmts(s.then), else: stmts(s.else) };
        case 'repeat':
          return { ...s, times: expr(s.times), body: stmts(s.body) };
        case 'while':
          return { ...s, cond: expr(s.cond), body: stmts(s.body) };
        case 'set_var':
          return { ...s, value: expr(s.value) };
        case 'list_add':
          return { ...s, item: expr(s.item) };
        case 'open_screen':
        case 'close_screen':
          return s;
      }
    });
  return {
    design: { ...project.design, components: project.design.components.map((c) => ({ ...c, id: swap(c.id), parent: c.parent === null ? null : swap(c.parent) })) },
    blocks: project.blocks.map((b): TopBlock => (b.type === 'event' ? { ...b, component: swap(b.component), body: stmts(b.body) } : b.type === 'proc_def' ? { ...b, body: stmts(b.body) } : { ...b, value: expr(b.value) })),
  };
}

/** Số khối của dự án, đếm như api (`AppProjects.blockCount`): mọi khối, kể cả khối giá trị. */
export function countBlocks(blocks: TopBlock[]): number {
  const expr = (e: Expr): number => {
    switch (e.type) {
      case 'math':
      case 'compare':
      case 'logic':
        return 1 + expr(e.a) + expr(e.b);
      case 'not':
      case 'text_length':
      case 'list_length':
        return 1 + expr(e.a);
      case 'join':
        return 1 + e.parts.reduce((sum, part) => sum + expr(part), 0);
      case 'random_int':
        return 1 + expr(e.from) + expr(e.to);
      case 'list_create':
        return 1 + e.items.reduce((sum, item) => sum + expr(item), 0);
      case 'list_get':
        return 1 + expr(e.index);
      case 'db_get':
        return 1 + expr(e.tag) + expr(e.fallback);
      default:
        return 1;
    }
  };
  const stmts = (list: Stmt[]): number =>
    list.reduce((sum, s) => {
      switch (s.type) {
        case 'set_prop':
          return sum + 1 + expr(s.value);
        case 'call':
          return sum + 1 + (s.args ?? []).reduce((n, arg) => n + expr(arg), 0);
        case 'proc_call':
          return sum + 1 + s.args.reduce((n, arg) => n + expr(arg), 0);
        case 'if':
          return sum + 1 + expr(s.cond) + stmts(s.then) + stmts(s.else);
        case 'repeat':
          return sum + 1 + expr(s.times) + stmts(s.body);
        case 'while':
          return sum + 1 + expr(s.cond) + stmts(s.body);
        case 'set_var':
          return sum + 1 + expr(s.value);
        case 'list_add':
          return sum + 1 + expr(s.item);
        case 'open_screen':
        case 'close_screen':
          return sum + 1;
      }
    }, 0);
  return blocks.reduce((sum, b) => sum + (b.type === 'declare' ? 1 + expr(b.value) : 1 + stmts(b.body)), 0);
}

/** Kết quả kiểm khối, hiện dạng "0 lỗi · 1 cảnh báo" (Figma V2-17). Lỗi: khối nhắc tới thứ không còn. Cảnh báo: trình xử lý trống, thành phần không dùng. */
export type BlockCheck = { errors: number; warnings: number };

export function checkBlocks(project: Project): BlockCheck {
  const screens = new Set(screensOf(project.design));
  const declared = project.blocks.filter((b) => b.type === 'declare').map((b) => (b as { name: string }).name);
  const vars = new Set(declared);
  /** Thủ tục sang số tham số. Tham số của thủ tục đang kiểm che biến toàn cục cùng tên. */
  const procs = new Map<string, number>();
  let locals = new Set<string>();
  const known = (name: string) => vars.has(name) || locals.has(name);
  let errors = 0;
  let warnings = 0;
  /** Thuộc tính có thật (và ghi được nếu `write`) ở thành phần: chặn khối trỏ vào thuộc tính rỗng hay không thuộc loại thành phần đó (api từ chối khi lưu). */
  const propOk = (component: string, prop: string, write: boolean): boolean => {
    const type = typeOf(project.design, component);
    if (!type || type === 'Screen') return false;
    const def = COMPONENT_DEFS[type].props.find((p) => p.name === prop);
    return !!def && (!write || def.writable);
  };
  const expr = (e: Expr) => {
    switch (e.type) {
      case 'get_prop':
        if (!propOk(e.component, e.prop, false)) errors++;
        break;
      case 'get_var':
        if (!known(e.name)) errors++;
        break;
      case 'math':
      case 'compare':
      case 'logic':
        expr(e.a);
        expr(e.b);
        break;
      case 'not':
      case 'text_length':
      case 'list_length':
        expr(e.a);
        break;
      case 'join':
        e.parts.forEach(expr);
        break;
      case 'random_int':
        expr(e.from);
        expr(e.to);
        break;
      case 'list_create':
        e.items.forEach(expr);
        break;
      case 'list_get':
        if (!known(e.name)) errors++;
        expr(e.index);
        break;
      case 'db_get':
        if (typeOf(project.design, e.component) !== 'TinyDB') errors++;
        expr(e.tag);
        expr(e.fallback);
        break;
    }
  };
  const stmts = (list: Stmt[]) => {
    for (const s of list) {
      switch (s.type) {
        case 'set_prop':
          if (!propOk(s.component, s.prop, true)) errors++;
          expr(s.value);
          break;
        case 'call': {
          const type = typeOf(project.design, s.component);
          const methods = type && type !== 'Screen' ? COMPONENT_DEFS[type].methods : null;
          const arity = methods && Object.hasOwn(methods, s.method) ? methods[s.method] : -1;
          if (arity < 0 || (s.args ?? []).length !== arity) errors++;
          (s.args ?? []).forEach(expr);
          break;
        }
        case 'proc_call':
          if (procs.get(s.name) !== s.args.length) errors++;
          s.args.forEach(expr);
          break;
        case 'if':
          expr(s.cond);
          stmts(s.then);
          stmts(s.else);
          break;
        case 'repeat':
          expr(s.times);
          stmts(s.body);
          break;
        case 'while':
          expr(s.cond);
          stmts(s.body);
          break;
        case 'set_var':
        case 'list_add':
          if (!known(s.name)) errors++;
          expr(s.type === 'set_var' ? s.value : s.item);
          break;
        case 'open_screen':
          if (!screens.has(s.screen)) errors++;
          break;
        case 'close_screen':
          break;
      }
    }
  };
  const handled = new Set<string>();
  const seen = new Set<string>();
  // Hai biến cùng tên: api từ chối khi lưu.
  errors += declared.length - vars.size;
  // Thủ tục khai trước khi kiểm thân (gọi thủ tục khai sau được); trùng tên, quá số lượng hay quá tham số: api từ chối khi lưu.
  for (const block of project.blocks) {
    if (block.type !== 'proc_def') continue;
    if (procs.has(block.name)) errors++;
    procs.set(block.name, block.params.length);
  }
  if (procs.size > MAX_PROCS) errors++;
  for (const block of project.blocks) {
    if (block.type === 'declare') {
      expr(block.value);
    } else if (block.type === 'proc_def') {
      if (block.params.length > MAX_PARAMS || new Set(block.params).size !== block.params.length) errors++;
      locals = new Set(block.params);
      if (block.body.length === 0) warnings++;
      stmts(block.body);
      locals = new Set();
    } else {
      // Hai trình xử lý cho cùng một sự kiện: api từ chối khi lưu.
      if (seen.has(`${block.component}.${block.event}`)) errors++;
      seen.add(`${block.component}.${block.event}`);
      const handlerType = typeOf(project.design, block.component);
      if (!handlerType || !eventsFor(handlerType).includes(block.event)) errors++;
      if (block.body.length === 0) warnings++;
      handled.add(block.component);
      stmts(block.body);
    }
  }
  // Nút và hẹn giờ không có trình xử lý nào là thành phần "chết".
  for (const c of project.design.components) if ((c.type === 'Button' || c.type === 'Timer' || c.type === 'ShakeSensor') && !handled.has(c.id)) warnings++;
  return { errors, warnings };
}

/** Phần tử một thành phần theo id. */
export function find(design: Design, id: string): Component | undefined {
  return design.components.find((component) => component.id === id);
}

/** Con trực tiếp của `parent` (null là gốc), theo thứ tự hiện. */
export function childrenOf(design: Design, parent: string | null): Component[] {
  return design.components.filter((component) => component.parent === parent);
}

/** Dời thành phần (cùng các con của nó) lên (-1) hay xuống (+1) giữa các thành phần cùng cha. */
export function moveComponent(project: Project, id: string, delta: -1 | 1): Project {
  const components = project.design.components;
  const subtree = (rootId: string) => components.filter((c) => c.id === rootId || isInside(components, c.id, rootId));
  const me = components.find((c) => c.id === id);
  if (!me) return project;
  const siblings = components.filter((c) => c.parent === me.parent && screenOf(c) === screenOf(me) && COMPONENT_DEFS[c.type].hidden === COMPONENT_DEFS[me.type].hidden);
  const index = siblings.findIndex((c) => c.id === id);
  const other = siblings[index + delta];
  if (!other) return project;
  const mine = subtree(id);
  const theirs = subtree(other.id);
  const first = delta < 0 ? theirs : mine;
  const second = delta < 0 ? mine : theirs;
  const start = components.indexOf(first[0]);
  const moved = [...second, ...first];
  const rest = components.filter((c) => !first.includes(c) && !second.includes(c));
  rest.splice(start, 0, ...moved);
  return { ...project, design: { ...project.design, components: rest } };
}
