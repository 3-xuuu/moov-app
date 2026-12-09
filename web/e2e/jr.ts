/** Dự án "moov-jr v1" nhỏ cho e2e Sân khấu Bé (cùng hình với `tools/jr-build/test/run-check.cjs`): Mèo ở trang 1, dải cờ xanh, đi 4, đi 4. Hình là hình thư viện nên `files` rỗng. */
export function jrProject(): Buffer {
  const project = {
    pages: ['page 1'],
    currentPage: 'page 1',
    'page 1': {
      textstartat: 0,
      sprites: ['Mèo 1'],
      md5: 'moov-farm.svg',
      num: 1,
      lastSprite: 'Mèo 1',
      'Mèo 1': {
        shown: true, type: 'sprite', md5: 'moov-cat.svg', id: 'Mèo 1', flip: false, name: 'Mèo', angle: 0, scale: 0.5, speed: 2, defaultScale: 0.5,
        sounds: ['moov-pop.wav'], xcoor: 240, ycoor: 180, cx: 70, cy: 70, w: 140, h: 140, homex: 240, homey: 180, homescale: 0.5, homeshown: true, homeflip: false,
        scripts: [[['onflag', 'null', 40, 31], ['forward', 4, 113, 31], ['forward', 4, 186, 31]]],
      },
      layers: ['Mèo 1'],
    },
  };
  return Buffer.from(JSON.stringify({ v: 1, project, files: {} }), 'utf8');
}
