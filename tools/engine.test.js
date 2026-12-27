import { test, before, after } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { openBench } from './bench.js';
import { ROOT } from './serve.js';
import { build, data } from './fixtures.js';

let b;
// A synthetic chart: grey ramp on top, saturated bars in the middle, a bright lamp on black below.
const chart = `(() => { const c = document.createElement('canvas'); c.width = 960; c.height = 640; const x = c.getContext('2d');
  for (let i = 0; i < 960; i++) { const v = Math.round(i / 959 * 255); x.fillStyle = 'rgb('+v+','+v+','+v+')'; x.fillRect(i, 0, 1, 214); }
  ['#c03030','#d08030','#c0c030','#30a040','#30a0a0','#3050c0','#8030b0','#c03090'].forEach((f, i) => { x.fillStyle = f; x.fillRect(i * 120, 214, 120, 213); });
  x.fillStyle = '#000'; x.fillRect(0, 427, 960, 213); x.fillStyle = '#fff'; x.fillRect(460, 500, 40, 40); return c.toDataURL('image/png'); })()`;
before(async () => { b = await openBench(); await b.page.evaluate(`window.load(${chart})`); });
after(() => b?.close());
const pixels = async (recipe, long = 960, tick = 0) => {
  const r = await b.page.evaluate(([r, l, t]) => window.pixels(r, l, t), [recipe, long, tick]);
  r.b = Buffer.from(r.b, 'base64');
  // readPixels starts at the bottom row
  return { ...r, at: (x, y) => { const i = ((r.h - 1 - Math.round(y * (r.h - 1))) * r.w + Math.round(x * (r.w - 1))) * 4; return [...r.b.subarray(i, i + 3)]; } };
};
const patch = (p, x, y, n = 9) => {
  const s = [0, 0, 0];
  for (let i = -n; i <= n; i++) for (let j = -n; j <= n; j++) p.at(x + i / p.w, y + j / p.h).forEach((v, k) => { s[k] += v; });
  return s.map(v => v / (2 * n + 1) ** 2);
};

test('fixtures match the current data', () => {
  assert.deepEqual(JSON.parse(readFileSync(`${ROOT}/engine/fixtures/resolve.json`)), JSON.parse(JSON.stringify(build())), 'run: node tools/fixtures.js');
});
test('looks only use known parameters, within range, with unique ids', () => {
  const known = new Map(data.params.params.map(p => [p.id, p]));
  const ids = data.looks.looks.map(l => l.id);
  assert.equal(new Set(ids).size, ids.length);
  for (const l of data.looks.looks) {
    assert.ok(data.looks.categories.some(c => c.id === l.cat), l.id);
    for (const [k, v] of Object.entries(l.params)) {
      const p = known.get(k); assert.ok(p, `${l.id}: ${k}`);
      if (typeof v === 'number') assert.ok(v >= p.min && v <= p.max, `${l.id}: ${k}=${v}`);
      else assert.equal(v.length, p.def.length, `${l.id}: ${k}`);
    }
  }
});
test('no look and no edits leaves the photo alone', async () => {
  const p = await pixels({ look: 'clean' });
  for (const x of [0.05, 0.25, 0.5, 0.75, 0.95]) p.at(x, 0.15).forEach(v => assert.ok(Math.abs(v - x * 255) < 3, `${x}: ${v}`));
  const red = patch(p, 0.06, 0.5); [192, 48, 48].forEach((v, i) => assert.ok(Math.abs(red[i] - v) < 3, String(red)));
});
test('strength 0 brings a film look back to the untouched photo', async () => {
  const p = await pixels({ look: 'greenhouse-400', strength: 0, params: { hsl: Array(24).fill(0), exposure: 0, temp: 0, tint: 0 } });
  p.at(0.5, 0.15).forEach(v => assert.ok(Math.abs(v - 127) < 4, String(v)));
});
test('every look renders: finite, not blank, keeps bright above dark', async () => {
  for (const l of data.looks.looks) {
    const p = await pixels({ look: l.id, params: { frame: 0, leak: 0, vignette: 0, l_distort: 0, mirror: 0, glitch: 0, reeded: 0, fisheye: 0, blur: 0, bits: 8, chem: 0 } }, 480);
    const dark = patch(p, 0.12, 0.17), mid = patch(p, 0.5, 0.17), light = patch(p, 0.88, 0.17);
    const y = c => c[0] * 0.21 + c[1] * 0.72 + c[2] * 0.07;
    assert.ok(y(dark) < y(mid) && y(mid) < y(light), `${l.id}: ${[dark, mid, light].map(y)}`);
    assert.ok(y(light) - y(dark) > 60, `${l.id} is flat`);
  }
});
test('halation glows red around a lamp', async () => {
  const p = await pixels({ look: 'neon-800t', params: { grain: 0 } });
  const near = patch(p, 0.467, 0.81, 2), far = patch(p, 0.1, 0.9, 4);
  assert.ok(near[0] - far[0] > 12 && near[0] - far[0] > near[2] - far[2], `${near} vs ${far}`);
});
test('preview and export agree on shadow brightness', async () => {
  const r = { look: 'newsprint-400', params: { shadows: 0.5, blacks: 0.5 } };
  const a = patch(await pixels(r, 480), 0.06, 0.8, 12)[1], c = patch(await pixels(r, 960), 0.06, 0.8, 24)[1];
  assert.ok(Math.abs(a - c) < 6, `${a} vs ${c}`);
});
test('masks, crop, rotate and frames change only what they should', async () => {
  const mask = Array(56).fill(0); [2, 0.25, 0.17, 0.1, 0.15, 0.3, 0, 1.5].forEach((v, i) => { mask[i] = v; });
  const a = await pixels({ look: 'clean' }), m = await pixels({ look: 'clean', photo: { mask } });
  assert.ok(m.at(0.25, 0.17)[0] - a.at(0.25, 0.17)[0] > 30); assert.ok(Math.abs(m.at(0.75, 0.17)[0] - a.at(0.75, 0.17)[0]) < 3);
  const r = await pixels({ look: 'clean', photo: { rot90: 1 } }); assert.deepEqual([r.w, r.h], [640, 960]);
  // One clockwise quarter turn: the dark left end of the ramp ends up at the top right.
  assert.ok(r.at(0.85, 0.05)[0] < 30 && r.at(0.85, 0.95)[0] > 220, `${r.at(0.85, 0.05)} ${r.at(0.85, 0.95)}`);
  const c = await pixels({ look: 'clean', photo: { crop: [0.5, 0, 0.5, 0.33] } }); assert.deepEqual([c.w, c.h], [480, 211]);
  assert.ok(Math.abs(c.at(0, 0.5)[0] - 128) < 4);
  const f = await pixels({ look: 'clean', params: { frame: 1 } }); assert.equal(f.w, 960 + 2 * 29); assert.ok(f.at(0.005, 0.5)[0] > 245);
});
const cube = (n, f) => { let s = `LUT_3D_SIZE ${n}\n`; for (let b = 0; b < n; b++) for (let g = 0; g < n; g++) for (let r = 0; r < n; r++) s += f(r / (n - 1), g / (n - 1), b / (n - 1)).join(' ') + '\n'; return s; };
test('an identity LUT changes nothing and an inverting one inverts', async () => {
  const a = patch(await pixels({ look: 'clean' }), 0.19, 0.5);
  await b.page.evaluate(t => window.lut(t), cube(17, (...c) => c)); const same = patch(await pixels({ look: 'clean' }), 0.19, 0.5);
  await b.page.evaluate(t => window.lut(t), cube(2, (...c) => c.map(v => 1 - v))); const inv = patch(await pixels({ look: 'clean' }), 0.19, 0.5);
  const half = patch(await pixels({ look: 'clean', params: { lut_amount: 0.5 } }), 0.19, 0.5);
  await b.page.evaluate(() => window.lut(null));
  a.forEach((v, i) => { assert.ok(Math.abs(same[i] - v) < 2, `${same}`); assert.ok(Math.abs(inv[i] - 255 + v) < 2, `${inv}`); assert.ok(Math.abs(half[i] - 127.5) < 2, `${half}`); });
});
test('camera log LUTs see 18% grey where the makers put it', async () => {
  await b.page.evaluate(t => window.lut(t), cube(17, (...c) => c));
  for (const [input, want] of [[1, 0.391], [2, 0.4106]]) { const g = (await pixels({ look: 'clean', params: { lut_input: input } })).at(118 / 255, 0.15)[1] / 255; assert.ok(Math.abs(g - want) < 0.008, `${input}: ${g}`); }
  await b.page.evaluate(() => window.lut(null));
});
test('masks stay on the same spot when the crop changes', async () => {
  const mask = Array(56).fill(0); [2, 0.75, 0.17, 0.08, 0.12, 0.3, 0, -3].forEach((v, i) => { mask[i] = v; });
  const p = await pixels({ look: 'clean', photo: { mask, crop: [0.5, 0, 0.5, 0.33] } });
  assert.ok(p.at(0.5, 0.5)[0] < 110 && p.at(0.95, 0.5)[0] > 235, `${p.at(0.5, 0.5)} ${p.at(0.95, 0.5)}`);
});
const painted = (w, h, js) => `(() => { const c = document.createElement('canvas'); c.width = ${w}; c.height = ${h}; const x = c.getContext('2d'); ${js}; return c.toDataURL('image/png'); })()`;
test('a painted mask changes only what was painted', async () => {
  const mask = Array(56).fill(0); mask[14] = 3; mask[14 + 7] = 2;   // second mask reads the green channel
  await b.page.evaluate(`window.extra('@brush', ${painted(64, 64, "x.fillStyle='#000'; x.fillRect(0,0,64,64); x.fillStyle='#0f0'; x.fillRect(0,0,16,16)")})`);
  const p = await pixels({ look: 'clean', photo: { mask } }), a = (await b.page.evaluate(() => window.extra('@brush', null)), await pixels({ look: 'clean' }));
  assert.ok(p.at(0.15, 0.1)[0] - a.at(0.15, 0.1)[0] > 25); assert.ok(Math.abs(p.at(0.6, 0.1)[0] - a.at(0.6, 0.1)[0]) < 3);
});
test('healing removes a lamp and keeps the light around it, turned or not', async () => {
  const heal = Array(60).fill(0); [0.5, 0.8125, 0.2, 0.8125, 0.07].forEach((v, i) => { heal[i] = v; });
  assert.ok((await pixels({ look: 'clean' })).at(0.5, 0.8125)[0] > 240);
  assert.ok((await pixels({ look: 'clean', photo: { heal, heal_n: 1 } })).at(0.5, 0.8125)[0] < 20);
  const c = await pixels({ look: 'clean', photo: { heal, heal_n: 1, crop: [0.25, 0.5, 0.5, 0.5] } });
  assert.ok(c.at(0.5, 0.625)[0] < 20, `${c.at(0.5, 0.625)}`);
});
test('a double exposure adds both pictures', async () => {
  await b.page.evaluate(`window.extra('@second', ${painted(96, 64, "x.fillStyle='#000'; x.fillRect(0,0,96,64); x.fillStyle='#fff'; x.fillRect(0,40,40,24)")})`);
  const p = await pixels({ look: 'clean', photo: { double: 1 } }); await b.page.evaluate(() => window.extra('@second', null));
  assert.ok(p.at(0.2, 0.9)[0] > 180 && p.at(0.8, 0.9)[0] < 8 && p.at(0.5, 0.8125)[0] > 180);
});
test('darkroom tools do what their names say', async () => {
  const clean = await pixels({ look: 'clean' }), look = async params => pixels({ look: 'clean', params });
  const sum = c => c[0] + c[1] + c[2], red = [0.06, 0.5], grey = [0.5, 0.15];
  const dense = await look({ density: 1 }); assert.ok(sum(patch(dense, ...red)) < sum(patch(clean, ...red)) - 25, 'dense colour is darker');
  assert.ok(Math.abs(sum(patch(dense, ...grey)) - sum(patch(clean, ...grey))) < 6, 'and leaves grey alone');
  const sil = await look({ bleach: 1 }), spread = c => Math.max(...c) - Math.min(...c); assert.ok(spread(patch(sil, ...red)) < spread(patch(clean, ...red)), 'silver mutes colour');
  const cy = patch(await look({ print_c: 1 }), ...grey); assert.ok(cy[0] < cy[1] - 10, 'cyan light removes red');
  const sq = await look({ squash: 1 }); assert.ok(sq.at(0.97, 0.15)[0] < clean.at(0.97, 0.15)[0] - 10 && Math.abs(sq.at(0.1, 0.15)[0] - clean.at(0.1, 0.15)[0]) < 4, 'only highlights are pressed');
});
test('gate weave and flicker move video and never touch a still', async () => {
  const r = { look: 'clean', params: { weave: 1, flicker: 1 } }, still = await pixels(r), clean = await pixels({ look: 'clean' }), a = await pixels(r, 960, 5), c = await pixels(r, 960, 40);
  assert.equal(Buffer.compare(still.b, clean.b), 0); assert.ok(Buffer.compare(a.b, c.b) !== 0 && Buffer.compare(a.b, clean.b) !== 0);
});
test('the browser reported no errors', () => assert.deepEqual(b.errors.filter(e => !e.includes('404')), []));
