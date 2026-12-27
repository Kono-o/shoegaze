// Turns a recipe (look + vibes + overrides) into one flat set of engine values.
// Resolve.kt does the same job in the app; engine/fixtures keeps them in step.
const clone = v => (Array.isArray(v) ? v.map(clone) : v);

export function resolve(data, recipe) {
  const look = data.looks.looks.find(l => l.id === recipe.look) ?? data.looks.looks[0];
  const out = {};
  for (const p of data.params.params) {
    const v = recipe.photo?.[p.id] ?? recipe.params?.[p.id] ?? look.params[p.id] ?? p.def;
    out[p.id] = clone(v);
  }
  for (const vibe of data.vibes.vibes) {
    const amount = recipe.vibes?.[vibe.id] ?? 0;
    if (!amount) continue;
    for (const [id, k] of Object.entries(vibe.add)) out[id] += amount * k;
  }
  for (const p of data.params.params) {
    if (typeof out[p.id] === 'number' && p.min !== undefined) {
      out[p.id] = Math.min(p.max, Math.max(p.min, out[p.id]));
    }
  }
  out.strength = Math.min(1, Math.max(0, recipe.strength ?? 1));
  return out;
}

// Monotone cubic through the points: never overshoots, so curves can't ring.
export function curveSampler(points) {
  const p = [...points].sort((a, b) => a[0] - b[0]);
  const n = p.length;
  if (n < 2) return x => x;
  const d = [], m = [];
  for (let i = 0; i < n - 1; i++) d.push((p[i + 1][1] - p[i][1]) / Math.max(p[i + 1][0] - p[i][0], 1e-5));
  m.push(d[0]);
  for (let i = 1; i < n - 1; i++) m.push(d[i - 1] * d[i] <= 0 ? 0 : (2 * d[i - 1] * d[i]) / (d[i - 1] + d[i]));
  m.push(d[n - 2]);
  return x => {
    if (x <= p[0][0]) return p[0][1];
    if (x >= p[n - 1][0]) return p[n - 1][1];
    let i = 0;
    while (x > p[i + 1][0]) i++;
    const h = Math.max(p[i + 1][0] - p[i][0], 1e-5), t = (x - p[i][0]) / h, t2 = t * t, t3 = t2 * t;
    return (2 * t3 - 3 * t2 + 1) * p[i][1] + (t3 - 2 * t2 + t) * h * m[i]
      + (-2 * t3 + 3 * t2) * p[i + 1][1] + (t3 - t2) * h * m[i + 1];
  };
}

export function bakeCurves(curves) {
  const [master, r, g, b] = curves.map(curveSampler);
  const px = new Float32Array(256 * 4);
  const cl = v => Math.min(1, Math.max(0, v));
  for (let i = 0; i < 256; i++) {
    const m = cl(master(i / 255));
    px.set([cl(r(m)), cl(g(m)), cl(b(m)), 1], i * 4);
  }
  return px;
}

/** Reads an Adobe .cube 3D LUT. Cube.kt accepts and refuses the same files. */
export function parseCube(text) {
  let size = 0; const v = [];
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim();
    if (!line || line[0] === '#' || line.startsWith('TITLE')) continue;
    const w = line.split(/\s+/);
    if (w[0] === 'LUT_3D_SIZE') { size = +w[1]; if (!(size >= 2 && size <= 65)) throw new Error('LUT size must be 2 to 65'); }
    else if (w[0] === 'LUT_1D_SIZE') throw new Error('That is a 1D LUT. Shoegaze needs a 3D one.');
    else if (w[0] === 'DOMAIN_MIN' ? w.slice(1).some(x => +x !== 0) : w[0] === 'DOMAIN_MAX' && w.slice(1).some(x => +x !== 1)) throw new Error('That LUT uses an unusual input range');
    else if (/^[-+.\d]/.test(w[0])) for (let i = 0; i < 3; i++) v.push(+w[i]);
  }
  if (!size || v.length !== size ** 3 * 3 || v.some(x => !Number.isFinite(x))) throw new Error('That LUT file is incomplete');
  return { size, rgb: Float32Array.from(v) };
}
