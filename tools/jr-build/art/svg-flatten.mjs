// Chuẩn hoá SVG của Moov cho ScratchJr: kiểm thẻ cho phép, trải thuộc tính trình bày từ <svg>/<g> xuống từng hình, gói trong <g id="<tên tệp>">.
// Lý do: bộ vẽ lại của ScratchJr (src/utils/SVG2Canvas.js) chỉ đọc thuộc tính của chính từng phần tử (không kế thừa), chỉ biết các thẻ
// g, path, ellipse, circle, rect, polygon, polyline, line và các lệnh đường M L H V C S Q T Z (không có cung A, không có transform).
const SHAPES = new Set(['path', 'ellipse', 'circle', 'rect', 'polygon', 'polyline', 'line']);
const INHERIT = ['fill', 'stroke', 'stroke-width', 'stroke-linejoin', 'stroke-linecap'];
const OWN = {
  path: ['d'], ellipse: ['cx', 'cy', 'rx', 'ry'], circle: ['cx', 'cy', 'r'], rect: ['x', 'y', 'width', 'height'],
  polygon: ['points'], polyline: ['points'], line: ['x1', 'y1', 'x2', 'y2'],
};
const ALLOWED_ATTR = new Set([...INHERIT, ...Object.values(OWN).flat(), 'id', 'xmlns', 'viewBox', 'width', 'height']);

// <rect rx> thành <path>: bộ vẽ lại không biết góc bo. Trước 25/12 rx bị bỏ mà không báo nên góc bo ra góc vuông (khói núi lửa thành ô chữ nhật).
const num = (n) => String(+n.toFixed(2));
function roundedRect(a) {
  const [x, y, w, h] = [a.x, a.y, a.width, a.height].map(Number);
  const rx = Math.min(Number(a.rx ?? a.ry), w / 2), ry = Math.min(Number(a.ry ?? a.rx), h / 2);
  const p = (px, py) => `${num(px)} ${num(py)}`;
  return `M${p(x + rx, y)} L${p(x + w - rx, y)} Q${p(x + w, y)} ${p(x + w, y + ry)} L${p(x + w, y + h - ry)} Q${p(x + w, y + h)} ${p(x + w - rx, y + h)}`
    + ` L${p(x + rx, y + h)} Q${p(x, y + h)} ${p(x, y + h - ry)} L${p(x, y + ry)} Q${p(x, y)} ${p(x + rx, y)} Z`;
}

export function flatten(src, id) {
  const fail = (m) => { throw new Error(`${id}: ${m}`); };
  if (/<!ENTITY|<script|<style|<use|<image|<defs|<clipPath|<linearGradient|<radialGradient|transform=|href=|\sstyle=|\sclass=|opacity=|<text/i.test(src)) fail('thẻ/thuộc tính không được phép (script, style, use, image, defs, gradient, transform, class, opacity, text)');
  const body = src.replace(/<\?xml[^>]*\?>/g, '').replace(/<!--[\s\S]*?-->/g, '');
  const tagRe = /<(\/?)([a-zA-Z]+)((?:\s+[a-zA-Z:-]+="[^"]*")*)\s*(\/?)>/g;
  let m, last = 0, root = null;
  const stack = [{ inh: {}, name: '#root' }];
  const out = [];
  while ((m = tagRe.exec(body))) {
    const between = body.slice(last, m.index);
    if (between.trim()) fail('văn bản lạ ngoài thẻ: ' + between.trim().slice(0, 30));
    last = tagRe.lastIndex;
    const [, closing, tag, rawAttrs, selfClose] = m;
    let name = tag;
    const attrs = {};
    for (const a of rawAttrs.matchAll(/([a-zA-Z:-]+)="([^"]*)"/g)) {
      if (!ALLOWED_ATTR.has(a[1])) fail(`thuộc tính không được phép: ${a[1]} trên <${name}>`);
      attrs[a[1]] = a[2];
    }
    if (closing) {
      const top = stack.pop();
      if (top.name !== name) fail(`đóng thẻ sai: </${name}>`);
      continue;
    }
    const parent = stack[stack.length - 1];
    if (name === 'svg' || name === 'g') {
      if (name === 'svg' && root) fail('chỉ một <svg>');
      if (name === 'svg') root = attrs;
      const inh = { ...parent.inh };
      for (const k of INHERIT) if (attrs[k] !== undefined) inh[k] = attrs[k];
      if (!selfClose) stack.push({ inh, name });
      continue;
    }
    if (!SHAPES.has(name)) fail(`thẻ không được phép: <${name}>`);
    if (!root) fail('hình nằm ngoài <svg>');
    const eff = { ...parent.inh };
    for (const k of INHERIT) if (attrs[k] !== undefined) eff[k] = attrs[k];
    if (eff.fill === undefined) fail(`<${name}> chưa có fill (bắt buộc ghi rõ, kể cả "none")`);
    for (const k of OWN[name]) {
      if (attrs[k] === undefined) fail(`<${name}> thiếu ${k}`);
    }
    if (name === 'rect' && (Number(attrs.rx) > 0 || Number(attrs.ry) > 0)) { attrs.d = roundedRect(attrs); name = 'path'; for (const k of ['x', 'y', 'width', 'height', 'rx', 'ry']) delete attrs[k]; }
    for (const k of Object.keys(attrs)) if (k !== 'id' && !INHERIT.includes(k) && !OWN[name].includes(k)) fail(`<${name}> không dùng được thuộc tính ${k}`);
    if (name === 'path') {
      if (/[^MmLlHhVvCcSsQqTtZz0-9eE.,\s-]/.test(attrs.d)) fail('path chỉ được dùng lệnh M L H V C S Q T Z: ' + attrs.d.slice(0, 40));
      if (!/^\s*[Mm]/.test(attrs.d)) fail('path phải bắt đầu bằng M');
    }
    const parts = [name];
    for (const k of OWN[name]) parts.push(`${k}="${attrs[k]}"`);
    parts.push(`fill="${eff.fill}"`);
    const sw = eff.stroke && eff.stroke !== 'none';
    if (sw) {
      parts.push(`stroke="${eff.stroke}"`);
      parts.push(`stroke-width="${eff['stroke-width'] ?? 1}"`);
      parts.push(`stroke-linejoin="${eff['stroke-linejoin'] ?? 'miter'}"`);
      parts.push(`stroke-linecap="${eff['stroke-linecap'] ?? 'butt'}"`);
    }
    for (const k of Object.keys(eff)) if (/^(fill|stroke)$/.test(k) && /(url|var)\(/.test(eff[k])) fail('fill/stroke chỉ nhận màu thường');
    out.push(`<${parts.join(' ')}/>`);
  }
  if (stack.length !== 1 || !root) fail('thẻ chưa đóng hoặc thiếu <svg>');
  if (body.slice(last).trim()) fail('có chữ thừa sau </svg>');
  const vb = (root.viewBox || '').trim().split(/\s+/).map(Number);
  if (vb.length !== 4 || vb.some((n) => !Number.isFinite(n)) || vb[0] !== 0 || vb[1] !== 0 || vb[2] <= 0 || vb[3] <= 0) fail('viewBox phải dạng "0 0 W H"');
  const [, , w, h] = vb;
  if (!out.length) fail('không có hình nào');
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${w} ${h}" width="${w}px" height="${h}px"><g id="${id}">${out.join('')}</g></svg>`;
  return { svg, width: w, height: h, shapes: out.length };
}
