import { expect, test } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import castle from '../src/features/student/ui/map/rooms/templates/castle.json';
import ice from '../src/features/student/ui/map/rooms/templates/ice.json';
import jungle from '../src/features/student/ui/map/rooms/templates/jungle.json';
import ocean from '../src/features/student/ui/map/rooms/templates/ocean.json';
import pyramid from '../src/features/student/ui/map/rooms/templates/pyramid.json';
import robot from '../src/features/student/ui/map/rooms/templates/robot.json';
import sky from '../src/features/student/ui/map/rooms/templates/sky.json';
import space from '../src/features/student/ui/map/rooms/templates/space.json';
import { checkScene, MAX_ROOMS } from '../src/shared/worldScene';

type Json = unknown;
type Case = {
  name: string;
  valid: boolean;
  error?: string;
  set?: Record<string, Json>;
  remove?: string[];
  scene?: Json;
  assets?: string[];
  baseWorld?: string;
  maxRooms?: number;
  expect?: Record<string, Json>;
};
type CaseFile = { baseline: Json; roomAsset: string; stickerAsset: string; cases: Case[] };

// Cùng file ca mẫu với `WorldScenesTest` (JUnit) của api: hai bên phải cho cùng kết quả (đạt hay không, và câu lỗi chứa cùng đoạn chữ) cho từng ca.
const file: CaseFile = JSON.parse(readFileSync(join(__dirname, '../../api/src/test/resources/world-scene-cases/cases.json'), 'utf-8'));

type Container = Record<string, Json> | Json[];
const isContainer = (value: Json): value is Container => typeof value === 'object' && value !== null;

/** Con trỏ JSON (RFC 6901, không có ký tự thoát trong ca mẫu) như `JsonNode.at` của Jackson; trả `undefined` nếu không có đường. */
function at(root: Json, pointer: string): Json {
  if (pointer === '') {
    return root;
  }
  let node = root;
  for (const key of pointer.slice(1).split('/')) {
    if (!isContainer(node)) {
      return undefined;
    }
    node = Array.isArray(node) ? node[Number(key)] : node[key];
  }
  return node;
}

// `put` và `remove` của `WorldScenesTest`: con trỏ cha phải tồn tại.
function put(root: Json, pointer: string, value: Json): void {
  const cut = pointer.lastIndexOf('/');
  const parent = cut === 0 ? root : at(root, pointer.slice(0, cut));
  const key = pointer.slice(cut + 1);
  if (Array.isArray(parent)) {
    parent[Number(key)] = value;
  } else if (isContainer(parent)) {
    (parent as Record<string, Json>)[key] = value;
  } else {
    throw new Error(`Con trỏ không trỏ tới đâu: ${pointer}`);
  }
}

function remove(root: Json, pointer: string): void {
  const parent = at(root, pointer.slice(0, pointer.lastIndexOf('/')));
  if (!isContainer(parent) || Array.isArray(parent)) {
    throw new Error(`Con trỏ không trỏ tới đối tượng: ${pointer}`);
  }
  delete parent[pointer.slice(pointer.lastIndexOf('/') + 1)];
}

function run(c: Case) {
  const scene: Json = structuredClone(c.scene !== undefined ? c.scene : file.baseline);
  for (const [pointer, value] of Object.entries(c.set ?? {})) {
    put(scene, pointer, structuredClone(value));
  }
  for (const pointer of c.remove ?? []) {
    remove(scene, pointer);
  }
  // `assets` là các id trung tâm đang sở hữu; ảnh phòng và ảnh đồ vật chỉ đúng loại của mình (như `Assets` trong `WorldScenesTest`).
  const owned = new Set(c.assets ?? []);
  return checkScene(scene, {
    baseWorld: c.baseWorld ?? 'castle',
    maxRooms: c.maxRooms ?? 12,
    roomAssets: new Set([...owned].filter((id) => id === file.roomAsset)),
    stickerAssets: new Set([...owned].filter((id) => id === file.stickerAsset)),
  });
}

test('có đủ ca mẫu dùng chung với api', () => {
  expect(file.cases.length).toBeGreaterThan(40);
});

for (const c of file.cases) {
  test(`cảnh thế giới (TS) khớp ca mẫu: ${c.name}`, () => {
    const result = run(c);
    if (c.valid) {
      expect(result.ok ? '' : result.error).toBe('');
      if (result.ok) {
        for (const [pointer, value] of Object.entries(c.expect ?? {})) {
          expect(at(result.scene, pointer)).toEqual(value);
        }
      }
    } else {
      expect(result.ok, `Phải bị từ chối: ${c.name}`).toBe(false);
      if (!result.ok) {
        // Như api: so không phân biệt hoa thường.
        expect(result.error.toLowerCase()).toContain((c.error ?? '').toLowerCase());
      }
    }
  });
}

// Như `WorldTemplatesTest.everyTemplatePassesTheWorldSceneRules`: chép mẫu rồi sửa không bao giờ ra cảnh không hợp lệ, và chuẩn hoá không đổi nội dung mẫu.
test('cả 8 mẫu thế giới qua luật cảnh với thế giới gốc của chính nó', () => {
  const templates = { sky, jungle, ocean, pyramid, space, robot, ice, castle };
  expect(Object.keys(templates)).toHaveLength(8);
  for (const [slug, template] of Object.entries(templates)) {
    const result = checkScene(template, { baseWorld: slug, maxRooms: MAX_ROOMS, roomAssets: new Set(), stickerAssets: new Set() });
    expect(result.ok ? '' : `${slug}: ${result.error}`).toBe('');
    if (result.ok) {
      expect(result.scene, `mẫu ${slug}`).toEqual(template);
    }
  }
});
