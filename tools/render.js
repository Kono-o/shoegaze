// node tools/render.js photo.jpg outDir [longSide] [look,look,...]
import { mkdir, writeFile, readFile } from 'node:fs/promises';
import { openBench } from './bench.js';
const [photo, out, long = '1200', only] = process.argv.slice(2);
if (!photo || !out) { console.error('usage: node tools/render.js photo.jpg outDir [longSide] [looks]'); process.exit(1); }
const b = await openBench();
await mkdir(out, { recursive: true });
await b.page.evaluate(u => window.load(u), `data:image/jpeg;base64,${(await readFile(photo)).toString('base64')}`);
for (const id of only ? only.split(',') : await b.page.evaluate('window.looks')) {
  const url = await b.page.evaluate(([l, n]) => window.shoot({ look: l }, n), [id, Number(long)]);
  await writeFile(`${out}/${id}.jpg`, Buffer.from(url.split(',')[1], 'base64'));
}
if (b.errors.length) console.error(b.errors.join('\n'));
await b.close();
