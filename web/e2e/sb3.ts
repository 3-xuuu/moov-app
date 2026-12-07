import { crc32 } from 'node:zlib';

/** Zip không nén (STORED, kích thước ở header cục bộ): đủ cho `Sb3Inspector` của api, không cần thư viện. */
function zip(files: Record<string, Buffer>): Buffer {
  const locals: Buffer[] = [];
  const central: Buffer[] = [];
  let offset = 0;
  for (const [name, data] of Object.entries(files)) {
    const nameBytes = Buffer.from(name, 'utf8');
    const crc = crc32(data);
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);
    local.writeUInt32LE(crc, 14);
    local.writeUInt32LE(data.length, 18);
    local.writeUInt32LE(data.length, 22);
    local.writeUInt16LE(nameBytes.length, 26);
    locals.push(local, nameBytes, data);
    const head = Buffer.alloc(46);
    head.writeUInt32LE(0x02014b50, 0);
    head.writeUInt16LE(20, 4);
    head.writeUInt16LE(20, 6);
    head.writeUInt32LE(crc, 16);
    head.writeUInt32LE(data.length, 20);
    head.writeUInt32LE(data.length, 24);
    head.writeUInt16LE(nameBytes.length, 28);
    head.writeUInt32LE(offset, 42);
    central.push(head, nameBytes);
    offset += local.length + nameBytes.length + data.length;
  }
  const directory = Buffer.concat(central);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(Object.keys(files).length, 8);
  end.writeUInt16LE(Object.keys(files).length, 10);
  end.writeUInt32LE(directory.length, 12);
  end.writeUInt32LE(offset, 16);
  return Buffer.concat([...locals, directory, end]);
}

const SVG_NAME = '0123456789abcdef0123456789abcdef.svg';
const SVG = '<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40"><circle cx="20" cy="20" r="18" fill="#f59e0b"/></svg>';

/** Dự án Scratch 3 nhỏ nhất mà trình soạn mở được: sân khấu, một sprite `Sprite1` có "khi bấm cờ xanh" nối với "đi 10 bước". */
export function stageProject(): Buffer {
  const costume = { assetId: '0123456789abcdef0123456789abcdef', name: 'c', md5ext: SVG_NAME, dataFormat: 'svg', rotationCenterX: 20, rotationCenterY: 20 };
  const project = {
    targets: [
      { isStage: true, name: 'Stage', variables: {}, lists: {}, broadcasts: {}, blocks: {}, currentCostume: 0, costumes: [costume], sounds: [], volume: 100, layerOrder: 0 },
      {
        isStage: false,
        name: 'Sprite1',
        variables: {},
        lists: {},
        broadcasts: {},
        blocks: {
          b1: { opcode: 'event_whenflagclicked', next: 'b2', parent: null, inputs: {}, fields: {}, shadow: false, topLevel: true, x: 40, y: 40 },
          b2: { opcode: 'motion_movesteps', next: null, parent: 'b1', inputs: { STEPS: [1, [4, '10']] }, fields: {}, shadow: false, topLevel: false },
        },
        currentCostume: 0,
        costumes: [costume],
        sounds: [],
        volume: 100,
        layerOrder: 1,
        visible: true,
        x: 0,
        y: 0,
        size: 100,
        direction: 90,
        draggable: false,
        rotationStyle: 'all around',
      },
    ],
    monitors: [],
    extensions: [],
    extensionURLs: {},
    meta: { semver: '3.0.0', vm: '0.2.0', agent: 'moov-e2e' },
  };
  return zip({ 'project.json': Buffer.from(JSON.stringify(project), 'utf8'), [SVG_NAME]: Buffer.from(SVG, 'utf8') });
}
