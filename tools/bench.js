// Opens the engine in headless Chrome. Used by the tests and the render tools.
import { chromium } from 'playwright-core';
import { serve } from './serve.js';

export async function openBench() {
  const server = await serve();
  const browser = await chromium.launch({
    executablePath: process.env.CHROME || undefined, channel: process.env.CHROME ? undefined : 'chrome',
    args: ['--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'],
  });
  const page = await browser.newPage();
  const errors = [];
  page.on('pageerror', e => errors.push(String(e)));
  page.on('console', m => m.type() === 'error' && errors.push(m.text()));
  const base = `http://127.0.0.1:${server.address().port}`;
  await page.goto(`${base}/lab/bench.html`);
  await page.waitForFunction('window.ready', null, { timeout: 90000 }).catch(() => { throw new Error('Engine did not start:\n' + errors.join('\n')); });
  return { page, base, errors, close: async () => { await browser.close(); server.close(); } };
}
