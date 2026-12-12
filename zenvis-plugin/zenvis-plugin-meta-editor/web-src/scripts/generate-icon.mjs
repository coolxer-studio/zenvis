import { writeFileSync } from 'node:fs';
import { deflateSync } from 'node:zlib';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const SIZE = 100;
const SCALE = 4;
const W = SIZE * SCALE;
const H = SIZE * SCALE;
const output = resolve(dirname(fileURLToPath(import.meta.url)), '../../plugin-meta-editor/icon.png');

function mix(a, b, t) {
  return a + (b - a) * t;
}

function roundedRectDistance(x, y, left, top, width, height, radius) {
  const cx = left + width / 2;
  const cy = top + height / 2;
  const qx = Math.abs(x - cx) - (width / 2 - radius);
  const qy = Math.abs(y - cy) - (height / 2 - radius);
  const outside = Math.hypot(Math.max(qx, 0), Math.max(qy, 0));
  return outside + Math.min(Math.max(qx, qy), 0) - radius;
}

function colorAt(x, y) {
  const distance = roundedRectDistance(x, y, 0, 0, SIZE, SIZE, 21);
  if (distance > 0) {
    return [0, 0, 0, 0];
  }

  const t = Math.min(1, Math.max(0, (x + y) / (SIZE * 1.55)));
  let r = mix(0x33, 0x7b, t);
  let g = mix(0x70, 0x5b, t);
  let b = mix(0xff, 0xff, t);

  const rim = Math.max(0, 1 + distance / 2.2);
  if (rim > 0) {
    r = mix(r, 255, rim * 0.26);
    g = mix(g, 255, rim * 0.26);
    b = mix(b, 255, rim * 0.26);
  }

  const shine = Math.exp(-(((x - 24) ** 2 + (y - 16) ** 2) / 900));
  r = mix(r, 255, shine * 0.2);
  g = mix(g, 255, shine * 0.2);
  b = mix(b, 255, shine * 0.2);

  const tableOuter = roundedRectDistance(x, y, 24, 27, 52, 46, 7);
  const tableInner = roundedRectDistance(x, y, 28, 31, 44, 38, 3.5);
  const inFrame = tableOuter <= 0 && tableInner > 0;
  const onGrid =
    tableInner <= 0 &&
    ((y >= 37.4 && y <= 39.6) ||
      (x >= 39.4 && x <= 41.6) ||
      (x >= 56.4 && x <= 58.6));

  if (inFrame || onGrid) {
    return [255, 255, 255, 255];
  }
  return [Math.round(r), Math.round(g), Math.round(b), 255];
}

const pixels = Buffer.alloc(W * H * 4);
for (let y = 0; y < H; y += 1) {
  for (let x = 0; x < W; x += 1) {
    const [r, g, b, a] = colorAt((x + 0.5) / SCALE, (y + 0.5) / SCALE);
    const offset = (y * W + x) * 4;
    pixels[offset] = r;
    pixels[offset + 1] = g;
    pixels[offset + 2] = b;
    pixels[offset + 3] = a;
  }
}

const raw = Buffer.alloc(SIZE * SIZE * 4);
for (let y = 0; y < SIZE; y += 1) {
  for (let x = 0; x < SIZE; x += 1) {
    let r = 0;
    let g = 0;
    let b = 0;
    let a = 0;
    for (let sy = 0; sy < SCALE; sy += 1) {
      for (let sx = 0; sx < SCALE; sx += 1) {
        const offset = ((y * SCALE + sy) * W + (x * SCALE + sx)) * 4;
        r += pixels[offset];
        g += pixels[offset + 1];
        b += pixels[offset + 2];
        a += pixels[offset + 3];
      }
    }
    const count = SCALE * SCALE;
    const offset = (y * SIZE + x) * 4;
    raw[offset] = Math.round(r / count);
    raw[offset + 1] = Math.round(g / count);
    raw[offset + 2] = Math.round(b / count);
    raw[offset + 3] = Math.round(a / count);
  }
}

const scanlines = Buffer.alloc(SIZE * (SIZE * 4 + 1));
for (let y = 0; y < SIZE; y += 1) {
  scanlines[y * (SIZE * 4 + 1)] = 0;
  raw.copy(scanlines, y * (SIZE * 4 + 1) + 1, y * SIZE * 4, (y + 1) * SIZE * 4);
}

const crcTable = new Uint32Array(256);
for (let n = 0; n < 256; n += 1) {
  let c = n;
  for (let k = 0; k < 8; k += 1) {
    c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
  }
  crcTable[n] = c >>> 0;
}

function crc32(buffer) {
  let crc = 0xffffffff;
  for (const byte of buffer) {
    crc = crcTable[(crc ^ byte) & 0xff] ^ (crc >>> 8);
  }
  return (crc ^ 0xffffffff) >>> 0;
}

function chunk(type, data) {
  const length = Buffer.alloc(4);
  length.writeUInt32BE(data.length);
  const body = Buffer.concat([Buffer.from(type, 'ascii'), data]);
  const checksum = Buffer.alloc(4);
  checksum.writeUInt32BE(crc32(body));
  return Buffer.concat([length, body, checksum]);
}

const header = Buffer.alloc(13);
header.writeUInt32BE(SIZE, 0);
header.writeUInt32BE(SIZE, 4);
header[8] = 8;
header[9] = 6;

const png = Buffer.concat([
  Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
  chunk('IHDR', header),
  chunk('IDAT', deflateSync(scanlines, { level: 9 })),
  chunk('IEND', Buffer.alloc(0)),
]);

writeFileSync(output, png);
console.log(`icon written: ${output} (${png.length} bytes)`);
