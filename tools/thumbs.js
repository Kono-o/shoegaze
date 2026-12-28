// Renders the look-picker thumbnails the app ships with.
import { writeFile, readFile, mkdir } from 'node:fs/promises';
import { openBench } from './bench.js';
import { ROOT } from './serve.js';
const b = await openBench();
const catalogue = JSON.parse(await readFile(`${ROOT}/engine/looks.json`)).looks;
const byCategory = JSON.parse(await readFile(`${ROOT}/lab/sample/scenes.json`));
for (const file of new Set(Object.values(byCategory))) {
  const scene = file === 'sample' ? 'portrait' : file;
  await b.page.evaluate(u => window.load(u), `data:image/jpeg;base64,${(await readFile(`${ROOT}/lab/sample/${file}.jpg`)).toString('base64')}`);
  const crop = await b.page.evaluate(() => {
    const a = window.sampleAspect;
    const w = Math.min(1, 1 / a), h = Math.min(1, a);
    return [(1-w)/2, (1-h)/2, w, h];
  });
  for (const {id: look} of catalogue.filter(l => (byCategory[l.cat] ?? 'sample') === file)) {
    const url = await b.page.evaluate(([l,crop]) => window.shoot({ look: l, params: { frame: 0, date_on: 0 }, photo: { crop } }, 300, 'image/webp', 0.82), [look, crop]);
    await writeFile(`${ROOT}/app/src/main/assets/thumbs/${look}.webp`, Buffer.from(url.split(',')[1], 'base64'));
  }
  const dir = `${ROOT}/app/src/main/assets/prints/${scene}`;
  await mkdir(dir, {recursive:true});
  for (const look of ['newsprint-400', 'party-2003', 'shoegaze', 'neon-800t', 'instant-600', 'clean']) {
    const url = await b.page.evaluate(l => window.shoot({look:l, params:{frame:0, date_on:0}}, 800, 'image/webp', 0.85), look);
    await writeFile(`${dir}/${look}.webp`, Buffer.from(url.split(',')[1], 'base64'));
  }
}
await b.close();
