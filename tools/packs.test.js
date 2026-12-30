import { test } from 'node:test';
import assert from 'node:assert/strict';
import { data } from './fixtures.js';
import { collection, readCollection } from '../lab/presets.js';

test('all catalogue looks travel together, without device IDs or external files', () => {
  const source = data.looks.looks.map(l => ({...l, lut: 'local-only'}));
  const file = collection(source);
  assert.ok(!file.includes('local-only'));
  const restored = readCollection(data, file);
  assert.equal(new Set(restored.map(l => l.id)).size, source.length);
  for (const [i, l] of restored.entries()) {
    assert.equal(l.name, source[i].name);
    assert.deepEqual(l.params, source[i].params);
  }
});

test('reject broken or oversized packs before adding any looks', () => {
  const file = JSON.parse(collection(data.looks.looks.slice(0, 2)));
  assert.throws(() => readCollection(data, JSON.stringify({...file, v: 2})));
  assert.throws(() => readCollection(data, JSON.stringify({...file, looks: [...file.looks, {}]})));
  assert.throws(() => collection(Array(257).fill(file.looks[0])));
});
