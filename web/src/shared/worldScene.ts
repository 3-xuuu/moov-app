import castle from '../features/student/ui/map/rooms/templates/castle.json';
import ice from '../features/student/ui/map/rooms/templates/ice.json';
import jungle from '../features/student/ui/map/rooms/templates/jungle.json';
import ocean from '../features/student/ui/map/rooms/templates/ocean.json';
import pyramid from '../features/student/ui/map/rooms/templates/pyramid.json';
import robot from '../features/student/ui/map/rooms/templates/robot.json';
import sky from '../features/student/ui/map/rooms/templates/sky.json';
import space from '../features/student/ui/map/rooms/templates/space.json';
import trailJungle from '../features/student/ui/map/rooms/templates/trail-jungle.json';
import trailOcean from '../features/student/ui/map/rooms/templates/trail-ocean.json';
import trailSpace from '../features/student/ui/map/rooms/templates/trail-space.json';
import trailSky from '../features/student/ui/map/rooms/templates/trail-sky.json';
import trailRobot from '../features/student/ui/map/rooms/templates/trail-robot.json';
import trailIce from '../features/student/ui/map/rooms/templates/trail-ice.json';
import trailCastle from '../features/student/ui/map/rooms/templates/trail-castle.json';
import trailPyramidH from '../features/student/ui/map/rooms/templates/trail-pyramid-h.json';
import trailPyramid from '../features/student/ui/map/rooms/templates/trail-pyramid.json';

/**
 * Luật cảnh của thế giới riêng (Nhóm 9, W4): kiểm CHẶT và chuẩn hoá JSON cảnh, để trình soạn báo lỗi tức thì. Đây là BẢN SAO của `WorldScenes.java` (api,
 * `content.internal.world`; kèm `FreeTextPolicy.java` cho tên phòng và `WorldCollectibles.java` cho danh mục đồ sưu tầm). Api vẫn kiểm lại mọi thứ ở lần lưu: bản này chỉ để không phải chờ máy chủ.
 *
 * Hai bên chạy CHUNG bộ ca mẫu `api/src/test/resources/world-scene-cases/cases.json` (`WorldScenesTest` ở api, `e2e/world-scenes.spec.ts` ở web). Đổi luật ở một bên thì đổi cả bên kia VÀ thêm ca
 * mẫu vào file đó. Câu lỗi giữ nguyên chữ của api (ca mẫu so theo đoạn chữ của lỗi).
 *
 * Ảnh KHÔNG BAO GIỜ là URL hay CSS: chỉ `{moov: "castle/gate"}` (danh sách cho phép lấy từ 8 file mẫu, như `WorldTemplates` của api) hoặc `{asset: <uuid>}` (ảnh của chính trung tâm, người gọi đưa
 * danh sách id đã sở hữu theo loại). Kết quả là bản dựng LẠI từ các trường đã kiểm (không giữ trường lạ).
 */

export type WorldArt = { moov: string } | { asset: string };
export type WorldObject = {
  id: string;
  art: WorldArt;
  x: number;
  y: number;
  w: number;
  motion: 'float' | 'sway' | 'blink' | 'hop' | 'none';
  collectible?: string;
};
export type WorldRoom = {
  id: string;
  name?: string;
  art: WorldArt;
  sky: [string, string, string];
  objects: WorldObject[];
  slots: [number, number][];
  chest: [number, number];
};
export type WorldScene = { rooms: WorldRoom[] };

export const ROOM_W = 360;
export const ROOM_H = 540;
/** Trần cứng của số phòng (setting `world.max_rooms` của trung tâm chỉ hạ được). */
export const MAX_ROOMS = 12;
export const MAX_SLOTS = 6;
export const MAX_OBJECTS = 12;
export const MAX_NAME = 40;
export const MIN_OBJECT_WIDTH = 16;
export const MAX_OBJECT_WIDTH = 128;
/** Cùng số với `ck_center_worlds_size` (V87) ở api. */
export const MAX_BYTES = 65536;

type Motion = WorldObject['motion'];
export const MOTIONS: readonly string[] = ['float', 'sway', 'blink', 'hop', 'none'] satisfies Motion[];

type TemplateJson = { rooms: { art: { moov: string }; objects: { art: { moov: string } }[] }[] };
const TEMPLATES: readonly TemplateJson[] = [sky, jungle, ocean, pyramid, space, robot, ice, castle];

// Danh sách ảnh Moov cho phép lấy từ chính các file mẫu (như `WorldTemplates.roomArt/objectArt` của api): ảnh nào chưa nằm trong mẫu nào thì không dùng được.
export const MOOV_ROOM_ART: ReadonlySet<string> = new Set(TEMPLATES.flatMap((t) => t.rooms.map((room) => room.art.moov)));
export const MOOV_OBJECT_ART: ReadonlySet<string> = new Set(TEMPLATES.flatMap((t) => t.rooms.flatMap((room) => room.objects.map((o) => o.art.moov))));

const PER_WORLD = 8;
const numbered = (world: string): string[] => Array.from({ length: PER_WORLD }, (_, i) => `${world}-${i + 1}`);

/** Danh mục đồ sưu tầm theo thế giới Moov (bản sao `WorldCollectibles.java`): Lâu Đài có tên riêng, các thế giới còn lại là `<thế giới>-1..8`. */
export const WORLD_COLLECTIBLES: Record<string, readonly string[]> = {
  castle: ['castle-crown', 'castle-key', 'castle-book', 'castle-candy', 'castle-rainbow', 'castle-bell', 'castle-throne', 'castle-star'],
  sky: numbered('sky'),
  jungle: numbered('jungle'),
  ocean: numbered('ocean'),
  pyramid: numbered('pyramid'),
  space: numbered('space'),
  robot: numbered('robot'),
  ice: numbered('ice'),
};

export type SceneCheck = { ok: true; scene: WorldScene } | { ok: false; error: string };

// ---------------------------------------------------------------------------------------------------------------------
// Bản sao `FreeTextPolicy.accept` (api, `shared.text`): tên phòng hiện cho học sinh nên không được mang đường liên lạc ra ngoài.
// Java dùng Pattern mặc định: `\s` và `\b` chỉ ASCII, `(?i)` chỉ ASCII. JS `\s` rộng hơn (có cả U+FEFF, vốn là ký tự ẩn phải bị từ chối), nên các lớp khoảng trắng viết tường minh.
// ---------------------------------------------------------------------------------------------------------------------

const ASCII_SPACE = String.raw` \t\n\x0B\f\r`;
const HIDDEN = /[\p{Cc}\p{Cf}\p{Zl}\p{Zp}]/u;
// Chữ đã qua NFKC nên `iu` (gấp chữ Unicode) không khác `(?i)` của Java: hai ký tự Unicode gấp được về ASCII (K Kelvin, s dài) đã thành ASCII sau NFKC.
const LINK_LIKE =
  /(https?:|www\.|@|[/\\]|\b[\p{L}\p{N}-]+\.(com|net|org|vn|info|biz|xyz|me|io|app|edu|gov|co|tv|cc|ly|link|shop|store|online|site|top|club|vip|pro|dev|page|live|tech|click|ink|one)\b)/iu;
const DIGIT_SEPARATORS = new RegExp(String.raw`(?<=\p{Nd})[${ASCII_SPACE}.,;:'\-–—_/\\()\[\]·•]+(?=\p{Nd})`, 'gu');
const PHONE_LIKE = /\p{Nd}{9,}/u;
const EDGE_SPACE = new RegExp(String.raw`^[\p{Z}${ASCII_SPACE}]+|[\p{Z}${ASCII_SPACE}]+$`, 'gu');
const LETTER_OR_DIGIT = /[\p{L}\p{N}]/u;

/** Chữ đã cắt khoảng trắng đầu cuối (kể cả NBSP U+00A0 và U+3000), hoặc `null` nếu không đạt. */
function acceptFreeText(raw: string, minLength: number, maxLength: number): string | null {
  const text = raw.replace(EDGE_SPACE, '');
  // Đếm theo code point (như `codePointCount`), không theo đơn vị UTF-16.
  const length = Array.from(text).length;
  if (length < minLength || length > maxLength || !LETTER_OR_DIGIT.test(text)) {
    return null;
  }
  // Kiểm trên bản NFKC (chữ số toàn chiều rộng thành ASCII) nhưng trả lại chữ người dùng gõ. U+3002 không có dạng tương thích ASCII trong NFKC.
  const checked = text.normalize('NFKC').replaceAll('。', '.');
  if (HIDDEN.test(checked) || LINK_LIKE.test(checked) || PHONE_LIKE.test(checked.replace(DIGIT_SEPARATORS, ''))) {
    return null;
  }
  return text;
}

// ---------------------------------------------------------------------------------------------------------------------
// Bản sao `WorldScenes.normalize`
// ---------------------------------------------------------------------------------------------------------------------

type Obj = Record<string, unknown>;

/** Lỗi nội dung cảnh (câu tiếng Việt cho người dùng); chỉ dùng trong file này, `checkScene` đổi thành kết quả. */
class Invalid extends Error {}

const ROOM_ID = /^[a-z0-9][a-z0-9-]{0,29}$/;
const OBJECT_ID = /^[a-z0-9][a-z0-9-]{0,19}$/;
const COLOR = /^#[0-9a-fA-F]{6}$/;
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

const isObject = (value: unknown): value is Obj => typeof value === 'object' && value !== null && !Array.isArray(value);
// Chỉ đọc trường của chính đối tượng (JSON người dùng gửi không được chạm tới prototype).
const field = (raw: Obj, name: string): unknown => (Object.hasOwn(raw, name) ? raw[name] : undefined);
// `isIntegralNumber` + `canConvertToInt` của Jackson: số nguyên vừa int32 (4294967296 bị từ chối dù là số nguyên).
const isInt = (value: unknown): value is number => typeof value === 'number' && Number.isInteger(value) && value >= -2147483648 && value <= 2147483647;

export function checkScene(
  raw: unknown,
  opts: { baseWorld: string; maxRooms: number; roomAssets: ReadonlySet<string>; stickerAssets: ReadonlySet<string> },
): SceneCheck {
  try {
    return { ok: true, scene: normalize(raw, opts) };
  } catch (error) {
    if (error instanceof Invalid) {
      return { ok: false, error: error.message };
    }
    throw error;
  }
}

function normalize(
  raw: unknown,
  opts: { baseWorld: string; maxRooms: number; roomAssets: ReadonlySet<string>; stickerAssets: ReadonlySet<string> },
): WorldScene {
  if (!isObject(raw)) {
    throw new Invalid('Cảnh phải là một đối tượng.');
  }
  rejectUnknown(raw, ['rooms'], 'Cảnh');
  const catalog = Object.hasOwn(WORLD_COLLECTIBLES, opts.baseWorld) ? WORLD_COLLECTIBLES[opts.baseWorld] : undefined;
  if (!catalog) {
    throw new Invalid('Thế giới gốc không hợp lệ.');
  }
  const rooms = field(raw, 'rooms');
  const limit = Math.min(Math.max(opts.maxRooms, 1), MAX_ROOMS);
  if (!Array.isArray(rooms) || rooms.length === 0 || rooms.length > limit) {
    throw new Invalid(`Thế giới cần từ 1 đến ${limit} phòng.`);
  }
  const outRooms: WorldRoom[] = [];
  const roomIds = new Set<string>();
  const collectibles = new Set<string>();
  let index = 0;
  for (const room of rooms as unknown[]) {
    index++;
    const where = `Phòng ${index}`;
    if (!isObject(room)) {
      throw new Invalid(`${where} không hợp lệ.`);
    }
    rejectUnknown(room, ['id', 'name', 'art', 'sky', 'objects', 'slots', 'chest'], where);
    const id = text(room, 'id', where);
    if (!ROOM_ID.test(id) || roomIds.has(id)) {
      throw new Invalid(`${where}: mã phòng sai dạng hoặc bị trùng.`);
    }
    roomIds.add(id);
    let name: string | undefined;
    const rawName = field(room, 'name');
    if (rawName !== undefined && rawName !== null) {
      if (typeof rawName !== 'string') {
        throw new Invalid(`${where}: tên phòng phải là chữ.`);
      }
      const accepted = acceptFreeText(rawName, 1, MAX_NAME);
      if (accepted === null) {
        throw new Invalid(`${where}: tên phòng không hợp lệ (1 đến ${MAX_NAME} ký tự, không có liên kết hay số điện thoại).`);
      }
      name = accepted;
    }
    const art = parseArt(field(room, 'art'), `${where}: ảnh nền`, MOOV_ROOM_ART, opts.roomAssets);
    const sky = parseSky(field(room, 'sky'), where);
    const rawObjects = field(room, 'objects');
    if (!Array.isArray(rawObjects)) {
      throw new Invalid(`${where}: thiếu danh sách đồ vật.`);
    }
    if (rawObjects.length > MAX_OBJECTS) {
      throw new Invalid(`${where}: tối đa ${MAX_OBJECTS} đồ vật.`);
    }
    const objectIds = new Set<string>();
    let hasCollectible = false;
    const objects: WorldObject[] = [];
    for (const rawObject of rawObjects as unknown[]) {
      const o = parseObject(rawObject, where, catalog, opts.stickerAssets);
      if (objectIds.has(o.id)) {
        throw new Invalid(`${where}: hai đồ vật trùng mã.`);
      }
      objectIds.add(o.id);
      if (o.collectible !== undefined) {
        if (hasCollectible) {
          throw new Invalid(`${where}: mỗi phòng chỉ giấu tối đa một món sưu tầm.`);
        }
        hasCollectible = true;
        if (collectibles.has(o.collectible)) {
          throw new Invalid(`${where}: món sưu tầm đã dùng ở phòng khác.`);
        }
        collectibles.add(o.collectible);
      }
      objects.push(o);
    }
    const rawSlots = field(room, 'slots');
    if (!Array.isArray(rawSlots)) {
      throw new Invalid(`${where}: thiếu danh sách chỗ đặt bài học.`);
    }
    if (rawSlots.length === 0 || rawSlots.length > MAX_SLOTS) {
      throw new Invalid(`${where}: cần từ 1 đến ${MAX_SLOTS} chỗ đặt bài học.`);
    }
    const slots = (rawSlots as unknown[]).map((slot) => parsePoint(slot, `${where}: chỗ đặt bài học`));
    const chest = parsePoint(field(room, 'chest'), `${where}: rương`);
    // Thứ tự khoá như bản dựng của api (id, name, art, sky, objects, slots, chest): cỡ lưu trữ tính trên đúng chuỗi này.
    outRooms.push({ id, ...(name !== undefined ? { name } : {}), art, sky, objects, slots, chest });
  }
  const scene: WorldScene = { rooms: outRooms };
  if (storedSize(scene) > MAX_BYTES) {
    throw new Invalid(`Cảnh quá lớn (tối đa ${MAX_BYTES / 1024} KB).`);
  }
  return scene;
}

/**
 * Cỡ của cảnh khi đã nằm trong jsonb: Postgres in thêm một khoảng trắng sau mỗi `:` và `,`, nên cộng số ký tự `:` và `,` (đếm cả trong chuỗi: ước lượng dư, không bao giờ thiếu) để chốt ở đây luôn
 * chặt hơn chốt của DB. Cùng cách đếm với `WorldScenes.storedSize`.
 */
function storedSize(scene: WorldScene): number {
  const compact = JSON.stringify(scene);
  let extra = 0;
  for (const c of compact) {
    if (c === ':' || c === ',') {
      extra++;
    }
  }
  return new TextEncoder().encode(compact).length + extra;
}

function parseObject(raw: unknown, where: string, catalog: readonly string[], stickerAssets: ReadonlySet<string>): WorldObject {
  if (!isObject(raw)) {
    throw new Invalid(`${where}: đồ vật không hợp lệ.`);
  }
  rejectUnknown(raw, ['id', 'art', 'x', 'y', 'w', 'motion', 'collectible'], `${where}: đồ vật`);
  const id = text(raw, 'id', `${where}: đồ vật`);
  if (!OBJECT_ID.test(id)) {
    throw new Invalid(`${where}: mã đồ vật sai dạng.`);
  }
  const art = parseArt(field(raw, 'art'), `${where}: ảnh đồ vật`, MOOV_OBJECT_ART, stickerAssets);
  const x = integer(raw, 'x', 0, ROOM_W, `${where}: đồ vật`);
  const y = integer(raw, 'y', 0, ROOM_H, `${where}: đồ vật`);
  const w = integer(raw, 'w', MIN_OBJECT_WIDTH, MAX_OBJECT_WIDTH, `${where}: đồ vật`);
  const motion = text(raw, 'motion', `${where}: đồ vật`);
  if (!isMotion(motion)) {
    throw new Invalid(`${where}: kiểu chuyển động không có.`);
  }
  const out: WorldObject = { id, art, x, y, w, motion };
  const collectible = field(raw, 'collectible');
  if (collectible !== undefined && collectible !== null) {
    if (typeof collectible !== 'string' || !catalog.includes(collectible)) {
      throw new Invalid(`${where}: món sưu tầm không thuộc thế giới gốc.`);
    }
    out.collectible = collectible;
  }
  return out;
}

const isMotion = (value: string): value is Motion => MOTIONS.includes(value);

function parseArt(raw: unknown, what: string, moovAllowed: ReadonlySet<string>, ownedAssets: ReadonlySet<string>): WorldArt {
  if (!isObject(raw) || Object.keys(raw).length !== 1) {
    throw new Invalid(`${what} không hợp lệ.`);
  }
  if (Object.hasOwn(raw, 'moov')) {
    const value = raw.moov;
    if (typeof value !== 'string' || !moovAllowed.has(value)) {
      throw new Invalid(`${what}: ảnh Moov không có trong danh sách.`);
    }
    return { moov: value };
  }
  const value = field(raw, 'asset');
  if (typeof value !== 'string' || !UUID_PATTERN.test(value)) {
    throw new Invalid(`${what} không hợp lệ.`);
  }
  // Cùng một lỗi cho "không có", "của trung tâm khác" và "sai loại": không dò được ảnh của trung tâm khác. Dạng uuid chữ thường đã được kiểm nên so chuỗi là đủ.
  if (!ownedAssets.has(value)) {
    throw new Invalid(`${what}: ảnh không dùng được (chưa tải lên hoặc sai loại).`);
  }
  return { asset: value };
}

function parseSky(raw: unknown, where: string): [string, string, string] {
  if (!Array.isArray(raw) || raw.length !== 3) {
    throw new Invalid(`${where}: nền cần đúng 3 màu.`);
  }
  const out: string[] = [];
  for (const color of raw as unknown[]) {
    if (typeof color !== 'string' || !COLOR.test(color)) {
      throw new Invalid(`${where}: màu nền phải dạng #rrggbb.`);
    }
    out.push(color.toLowerCase());
  }
  return [out[0], out[1], out[2]];
}

function parsePoint(raw: unknown, what: string): [number, number] {
  if (!Array.isArray(raw) || raw.length !== 2 || !isInt(raw[0]) || !isInt(raw[1])) {
    throw new Invalid(`${what} phải là cặp số nguyên.`);
  }
  const x = raw[0] + 0;
  const y = raw[1] + 0;
  if (x < 0 || x > ROOM_W || y < 0 || y > ROOM_H) {
    throw new Invalid(`${what} nằm ngoài khung phòng.`);
  }
  return [x, y];
}

function integer(raw: Obj, name: string, min: number, max: number, what: string): number {
  const value = field(raw, name);
  if (!isInt(value) || value < min || value > max) {
    throw new Invalid(`${what}: ${name} phải là số nguyên từ ${min} đến ${max}.`);
  }
  // `+ 0` đổi -0 thành 0 (JSON.parse("-0") ra -0; Jackson đọc là số nguyên 0).
  return value + 0;
}

function text(raw: Obj, name: string, what: string): string {
  const value = field(raw, name);
  if (typeof value !== 'string') {
    throw new Invalid(`${what}: thiếu ${name}.`);
  }
  return value;
}

function rejectUnknown(raw: Obj, allowed: readonly string[], what: string): void {
  for (const key of Object.keys(raw)) {
    if (!allowed.includes(key)) {
      throw new Invalid(`${what} có trường lạ.`);
    }
  }
}

// ---------------------------------------------------------------------------------------------------------------------
// Cảnh đường mòn (Nhóm 13): bản sao `WorldScenes.trail` của api. Chấm bài theo THỨ TỰ; toạ độ là phần mười phần trăm của ảnh (0 đến 1000).
// ---------------------------------------------------------------------------------------------------------------------

export type TrailScene = {
  kind: 'trail';
  tile: { art: WorldArt; ratio: [number, number]; sky: string; pins: [number, number][]; /** Vắng là đi dọc; `h` là đi ngang (trái sang phải). */ dir?: 'h' };
};
export type TrailCheck = { ok: true; scene: TrailScene } | { ok: false; error: string };

/** Số chấm bài tối đa trên một ảnh, và khoảng tỉ lệ cao/rộng của ảnh (nhân 100). Cùng số với `WorldScenes` ở api. */
export const MAX_PINS = 12;
export const MIN_TILE_ASPECT = 80;
export const MAX_TILE_ASPECT = 160;
export const PIN_MAX = 1000;

/** Mẫu đường mòn của Moov (như `WorldTemplates.trail*` của api): slug thế giới sang cảnh, và danh sách ảnh tile cho phép. */
export const TRAIL_TEMPLATES: Readonly<Record<string, TrailScene>> = { pyramid: trailPyramid as TrailScene, 'pyramid-h': trailPyramidH as TrailScene, jungle: trailJungle as TrailScene, ocean: trailOcean as TrailScene, space: trailSpace as TrailScene, robot: trailRobot as TrailScene, ice: trailIce as TrailScene, castle: trailCastle as TrailScene, sky: trailSky as TrailScene };
/**
 * Ảnh tile CŨ mà mẫu không còn dùng (Nhóm 14 thay bằng `<slug>/road`), nhưng thế giới riêng của trung tâm đã chép thì vẫn trỏ tới với chấm của ảnh cũ: phải còn hợp lệ, giữ đúng tỉ lệ. Bản sao của
 * `RETIRED_TRAIL_ART` trong `WorldTemplates.java`.
 */
const RETIRED_TRAIL_ART: readonly [string, [number, number]][] = [['robot/tile', [1024, 1184]]];
/** Tỉ lệ `[rộng, cao]` của từng ảnh tile Moov (theo mẫu), để trình soạn không phải đoán. */
export const MOOV_TRAIL_RATIO: ReadonlyMap<string, [number, number]> = new Map([...Object.values(TRAIL_TEMPLATES).map((t): [string, [number, number]] => [(t.tile.art as { moov: string }).moov, t.tile.ratio]), ...RETIRED_TRAIL_ART]);
export const MOOV_TRAIL_ART: ReadonlySet<string> = new Set(MOOV_TRAIL_RATIO.keys());

/** Ảnh cũ chỉ còn để thế giới đã dùng nó chạy tiếp: trình soạn không mời chọn mới. */
export const isRetiredTrailArt = (id: string): boolean => RETIRED_TRAIL_ART.some(([old]) => old === id);

export function isTrailScene(raw: unknown): boolean {
  return isObject(raw) && field(raw, 'kind') === 'trail';
}

export function checkTrail(raw: unknown, opts: { tileAssets: ReadonlySet<string>; moovTrailArt: ReadonlySet<string> }): TrailCheck {
  try {
    return { ok: true, scene: normalizeTrail(raw, opts) };
  } catch (error) {
    if (error instanceof Invalid) {
      return { ok: false, error: error.message };
    }
    throw error;
  }
}

function normalizeTrail(raw: unknown, opts: { tileAssets: ReadonlySet<string>; moovTrailArt: ReadonlySet<string> }): TrailScene {
  if (!isObject(raw)) {
    throw new Invalid('Cảnh phải là một đối tượng.');
  }
  rejectUnknown(raw, ['rooms', 'kind', 'tile'], 'Cảnh');
  if (Object.hasOwn(raw, 'rooms')) {
    throw new Invalid('Cảnh đường mòn không có phòng.');
  }
  const tile = field(raw, 'tile');
  if (!isObject(tile)) {
    throw new Invalid('Cảnh đường mòn thiếu ảnh nền.');
  }
  rejectUnknown(tile, ['art', 'ratio', 'sky', 'pins', 'dir'], 'Ảnh đường mòn');
  const dirRaw = Object.hasOwn(tile, 'dir') ? tile.dir : undefined;
  if (dirRaw !== undefined && dirRaw !== null && dirRaw !== 'v' && dirRaw !== 'h') {
    throw new Invalid('Hướng đi phải là "v" (dọc) hoặc "h" (ngang).');
  }
  const horizontal = dirRaw === 'h';
  const artRaw = field(tile, 'art');
  if (!isObject(artRaw) || Object.keys(artRaw).length !== 1) {
    throw new Invalid('Ảnh nền không hợp lệ.');
  }
  let art: WorldArt;
  if (Object.hasOwn(artRaw, 'moov')) {
    const value = artRaw.moov;
    if (typeof value !== 'string' || !opts.moovTrailArt.has(value)) {
      throw new Invalid('Ảnh nền Moov không có trong danh sách.');
    }
    if (value.endsWith('-h') !== horizontal) {
      throw new Invalid('Ảnh nền Moov không hợp hướng đi của bản đồ.');
    }
    art = { moov: value };
  } else {
    const value = field(artRaw, 'asset');
    if (typeof value !== 'string' || !UUID_PATTERN.test(value)) {
      throw new Invalid('Ảnh nền không hợp lệ.');
    }
    if (!opts.tileAssets.has(value)) {
      throw new Invalid('Ảnh nền không dùng được (chưa tải lên hoặc sai loại).');
    }
    art = { asset: value };
  }
  const ratio = field(tile, 'ratio');
  if (!Array.isArray(ratio) || ratio.length !== 2 || !isInt(ratio[0]) || !isInt(ratio[1])) {
    throw new Invalid('Tỉ lệ ảnh phải là cặp số nguyên.');
  }
  const [w, h] = ratio as [number, number];
  // Đi ngang: ảnh xoay 90 độ, nên chiều "dài" là chiều rộng.
  const along = horizontal ? w : h;
  const across = horizontal ? h : w;
  if (w < 1 || w > (horizontal ? 8192 : 4096) || h < 1 || h > 8192 || along * 100 < across * MIN_TILE_ASPECT || along * 100 > across * MAX_TILE_ASPECT) {
    throw new Invalid(horizontal ? 'Tỉ lệ ảnh nằm ngoài khoảng cho phép (rộng bằng 0,8 đến 1,6 lần cao).' : 'Tỉ lệ ảnh nằm ngoài khoảng cho phép (cao bằng 0,8 đến 1,6 lần rộng).');
  }
  const sky = field(tile, 'sky');
  if (typeof sky !== 'string' || !COLOR.test(sky)) {
    throw new Invalid('Màu nền phải dạng #rrggbb.');
  }
  const pins = field(tile, 'pins');
  if (!Array.isArray(pins) || pins.length === 0 || pins.length > MAX_PINS) {
    throw new Invalid(`Cần từ 1 đến ${MAX_PINS} chấm bài trên ảnh.`);
  }
  const outPins: [number, number][] = [];
  for (const pin of pins as unknown[]) {
    if (!Array.isArray(pin) || pin.length !== 2 || !isInt(pin[0]) || !isInt(pin[1])) {
      throw new Invalid('Chấm bài phải là cặp số nguyên.');
    }
    if (pin[0] < 0 || pin[0] > PIN_MAX || pin[1] < 0 || pin[1] > PIN_MAX) {
      throw new Invalid('Chấm bài nằm ngoài ảnh.');
    }
    outPins.push([pin[0], pin[1]]);
  }
  return { kind: 'trail', tile: { ...(horizontal ? { dir: 'h' as const } : {}), art, ratio: [w, h], sky: sky.toLowerCase(), pins: outPins } };
}
