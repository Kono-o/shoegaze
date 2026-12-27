// Renders the look-picker thumbnails the app ships with.
import { writeFile, readFile } from 'node:fs/promises';
import { openBench } from './bench.js';
import { ROOT } from './serve.js';
const b = await openBench();
await b.page.evaluate(u => window.load(u), `data:image/jpeg;base64,${(await readFile(`${ROOT}/lab/sample/sample.jpg`)).toString('base64')}`);
for (const look of await b.page.evaluate('window.looks')) {
  const url = await b.page.evaluate(l => window.shoot({ look: l, params: { frame: 0, date_on: 0 }, photo: { crop: [0.27, 0.02, 0.44, 0.66] } }, 300, 'image/webp', 0.82), look);
  await writeFile(`${ROOT}/app/src/main/assets/thumbs/${look}.webp`, Buffer.from(url.split(',')[1], 'base64'));
}
await b.close();
