// Opens the engine in headless Chrome. Used by the tests and the render tools.
import { chromium } from 'playwright-core';
import { serve } from './serve.js';

// The real graphics chip is many times faster; machines without one (CI) fall back to software.
const GPU = ['--use-gl=angle', '--use-angle=gl-egl', '--ignore-gpu-blocklist'];
const SOFTWARE = ['--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'];

export async function openBench() {
  const server = await serve();
  const base = `http://127.0.0.1:${server.address().port}`;
  let why = '';
  for (const args of process.env.SOFTWARE ? [SOFTWARE] : [GPU, SOFTWARE]) {
    const browser = await chromium.launch({ executablePath: process.env.CHROME || undefined, channel: process.env.CHROME ? undefined : 'chrome', args });
    const page = await browser.newPage(), errors = [];
    page.on('pageerror', e => errors.push(String(e)));
    page.on('console', m => m.type() === 'error' && errors.push(m.text()));
    await page.goto(`${base}/lab/bench.html`);
    const ok = await Promise.race([
      page.waitForFunction('window.ready', null, { timeout: 90000 }).then(() => true, () => false),
      page.waitForEvent('pageerror', { timeout: 90000 }).then(() => false, () => false)]);
    if (ok) return { page, base, errors, close: async () => { await browser.close(); server.close(); } };
    why = errors.join('\n'); await browser.close();
  }
  server.close();
  throw new Error(`Engine did not start:\n${why}`);
}
