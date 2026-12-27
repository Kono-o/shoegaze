// Writes the cases Resolve.kt must reproduce. Run after changing params, vibes or resolve.js.
import { readFileSync, writeFileSync } from 'node:fs';
import { ROOT } from './serve.js';
import { resolve, bakeCurves } from '../lab/resolve.js';
const read = n => JSON.parse(readFileSync(`${ROOT}/engine/${n}.json`));
export const data = { params: read('params'), vibes: read('vibes'), looks: read('looks'), pipeline: read('pipeline') };
export const recipes = [
  { look: 'clean' },
  { look: 'neon-800t', strength: 0.6, vibes: { dream: 1, warmth: -0.5 } },
  { look: 'party-2003', vibes: { grit: 1 }, params: { s_noise: 0.9, exposure: -0.4 } },
  { look: 'shoegaze', vibes: { faded: -1, dream: -1 }, params: { grade: [0.9, 0.5, 0, 0, 0, 0, 0.1, 0.2, 0.1] } },
  { look: 'no-such-look', strength: 7, photo: { rot90: 1, crop: [0.1, 0.1, 0.5, 0.5] } },
];
const curves = [[[0, 0.05], [0.3, 0.2], [0.7, 0.85], [1, 1]], [[0, 0], [1, 0.9]], [[0, 0], [0.5, 0.6], [1, 1]], [[0, 0.1], [1, 1]]];
export const build = () => ({
  resolve: recipes.map(recipe => ({ recipe, values: resolve(data, recipe) })),
  curves: { points: curves, baked: [...bakeCurves(curves)].map(v => +v.toFixed(6)) },
});
if (process.argv[1]?.endsWith('fixtures.js')) writeFileSync(`${ROOT}/engine/fixtures/resolve.json`, JSON.stringify(build()));
