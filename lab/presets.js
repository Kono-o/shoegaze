// Same v1 interchange object as LookCode.file in the Android app.
import { resolve } from './resolve.js';

export function preset(data, recipe) {
  const look = data.looks.looks.find(l => l.id === recipe.look);
  const values = resolve(data, recipe);
  const keys = new Set([...Object.keys(look.params), ...Object.keys(recipe.params ?? {})]);
  for (const v of data.vibes.vibes) {
    if (recipe.vibes?.[v.id]) for (const id of Object.keys(v.add)) keys.add(id);
  }
  const params = Object.fromEntries(data.params.params.filter(p => keys.has(p.id) && !p.photo)
    .map(p => [p.id, values[p.id]]));
  return { v: 1, id: 'shared', name: look.name, era: look.era, cat: 'mine', box: look.box,
    blurb: look.blurb, mix: values.strength, params };
}

export function readPreset(data, json, id) {
  const l = JSON.parse(json);
  if ((l.v ?? 1) !== 1 || !l.params || typeof l.params !== 'object' || Array.isArray(l.params) ||
      typeof l.name !== 'string' || !Array.isArray(l.box) || l.box.length !== 2 ||
      !l.box.every(c => /^#[a-f0-9]{6}$/i.test(c))) throw Error('Choose a Shoegaze v1 preset.');
  const params = {};
  for (const p of data.params.params) {
    if (p.photo || !Object.hasOwn(l.params, p.id)) continue;
    const value = l.params[p.id];
    const clamp = x => Math.max(p.min ?? -10, Math.min(p.max ?? 10, x));
    if (p.id === 'curve') {
      if (Array.isArray(value) && value.length === 4 && value.every(c =>
          Array.isArray(c) && c.length >= 2 && c.length <= 16 && c.every(pt =>
            Array.isArray(pt) && pt.length === 2 && pt.every(x => Number.isFinite(x) && x >= 0 && x <= 1)))) {
        params.curve = value;
      }
    } else if (Array.isArray(p.def)) {
      if (Array.isArray(value) && value.length === p.def.length && value.every(Number.isFinite))
        params[p.id] = value.map(clamp);
    } else if (Number.isFinite(value)) params[p.id] = clamp(value);
  }
  return { id, cat: 'mine', name: l.name.slice(0, 40) || 'Shared look', box: l.box,
    blurb: String(l.blurb ?? '').slice(0, 160), era: data.looks.looks.some(x => x.era === l.era) ? l.era : 'Today',
    mix: Number.isFinite(l.mix) ? Math.max(0, Math.min(1, l.mix)) : 1, params };
}

// Packs contain ordinary v1 presets. Assign fresh IDs so files can't replace existing looks.
export function readCollection(data, text) {
  if (new TextEncoder().encode(text).length > 4194304) throw Error('Limit packs to 4 MiB.');
  const payload = JSON.parse(text);
  const pack = payload?.kind === 'shoegaze.looks';
  if (pack && (payload.v !== 1 || !Array.isArray(payload.looks) ||
      payload.looks.length < 1 || payload.looks.length > 256)) throw Error('Invalid preset pack.');
  const list = pack ? payload.looks : [payload];
  return list.map((raw, i) => {
    const json = JSON.stringify(raw);
    if (new TextEncoder().encode(json).length > 131072) throw Error('Preset is too large.');
    return readPreset(data, json, 'my-' + (data.looks.looks.length + i));
  });
}

export function collection(looks) {
  if (!looks.length || looks.length > 256) throw Error('Select 1 to 256 looks.');
  const text = JSON.stringify({ v: 1, kind: 'shoegaze.looks',
    looks: looks.map(({name, box, era, blurb, mix, params}) =>
      ({ v: 1, id: 'shared', cat: 'mine', name, box, era, blurb, mix, params })) });
  if (new TextEncoder().encode(text).length > 4194304) throw Error('Limit packs to 4 MiB.');
  return text;
}
