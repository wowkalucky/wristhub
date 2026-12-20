// Plays the «Ремонти» watch page on the Mac the way the lite engine would: its imports stubbed, a canvas that accepts
// only what the watch draws with, and the JS built-ins the watch lacks removed — so a crash shows up here, not on the wrist.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, writeFileSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import * as view from '../watch-build/entry/src/main/js/MainAbility/common/buildview.js';

const PAGE = new URL('../watch-build/entry/src/main/js/MainAbility/pages/index/index.js', import.meta.url);
const reply = JSON.parse(readFileSync(new URL('./fixtures/remonty-state.json', import.meta.url), 'utf8'));

// What the lite canvas offers (as used by the Svitlo and Boxes pages that run on the watch).
const CANVAS = new Set(['beginPath', 'arc', 'stroke', 'moveTo', 'lineTo', 'fillRect']);
function canvas(log) {
  const ctx = {};
  for (const m of CANVAS) ctx[m] = (...a) => {
    a.forEach((x) => assert.ok(Number.isFinite(x), `${m}(${a}) — not a finite number`));
    if (m === 'arc') assert.ok(a[3] >= 0 && a[4] >= 0 && a[4] <= 2 * Math.PI + 1e-6, `arc angles ${a[3]}..${a[4]} — the lite canvas draws nothing outside 0..2π`);
    log.push(m);
  };
  return new Proxy(ctx, { get(t, k) { if (k in t || ['fillStyle', 'strokeStyle', 'lineWidth'].indexOf(k) >= 0) return t[k]; throw new Error(`canvas.${String(k)} is not on the watch`); } });
}

// Built-ins the lite engine lacks (found the hard way): taken away while the page runs.
const MISSING = [[Number.prototype, 'toFixed'], [String.prototype, 'padStart'], [String.prototype, 'includes'], [Array.prototype, 'includes']];
function liteLike(fn) {
  const saved = MISSING.map(([o, k]) => [o, k, o[k]]);
  for (const [o, k] of MISSING) delete o[k];
  try { return fn(); } finally { for (const [o, k, v] of saved) o[k] = v; }
}

async function loadPage(answer) {
  const src = readFileSync(PAGE, 'utf8').split('\n').filter((l) => !l.startsWith('import ')).join('\n')
    .replace('export default', 'globalThis.__page =');
  const dir = mkdtempSync(join(tmpdir(), 'wpage-'));
  const f = join(dir, 'page.mjs');
  writeFileSync(f, 'const { createHubLink, buildPage, go, footer, COLORS, createClient, timer, loadRaw, saveRaw } = globalThis.__deps;\n' + src);
  globalThis.__deps = {
    ...view,
    createHubLink: () => ({ request: (app, type, payload, ok, fail) => (answer ? ok(answer) : fail()) }),
    createClient: () => ({ close() {} }), timer: { set() {}, clear() {} },
    loadRaw: (k, cb) => cb(null), saveRaw() {},
  };
  await import(f + '?' + Math.random());
  const def = globalThis.__page;
  const log = [];
  const page = Object.assign({}, def.data, def);
  page.$refs = { pic: { getContext: () => canvas(log) } };
  return { page, log };
}

const TEXTS = ['a', 'bText', 'bOk', 'bOver', 'c', 'd', 'e', 'r0h', 'r0s', 'r1h', 'r1s', 'r2h', 'r2s', 'updatedText', 'updatedWarnText'];
function shown(p) {
  for (const k of TEXTS) assert.equal(typeof p[k], 'string', `${k} is a string`);
  assert.ok(!/малювання/.test(p.updatedWarnText), `drawing failed: ${p.updatedWarnText}`);
}

test('every page and every swipe draws on a lite-like engine without breaking', async () => {
  const { page, log } = await loadPage(reply);
  liteLike(() => {
    page.onInit(); page.onShow(); shown(page);
    assert.ok(log.indexOf('arc') >= 0, 'the ring is drawn');
    for (const dir of ['left', 'right', 'right', 'left', 'up', 'down', 'left', 'left', 'right', 'right', 'right', 'left']) {
      page.onSwipe({ direction: dir }); shown(page);
    }
  });
});

test('no reply and a lost link still render', async () => {
  const { page } = await loadPage(null);
  liteLike(() => { page.onInit(); page.onShow(); shown(page); page.onSwipe({ direction: 'left' }); shown(page); });
  assert.ok(page.updatedWarnText.includes('немає зв'), page.updatedWarnText);
});

test('the replay catches what used to crash the watch', () => {
  assert.throws(() => liteLike(() => (1.5).toFixed(1)));
});
