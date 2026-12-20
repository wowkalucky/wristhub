import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join } from 'node:path';

// The watch's lite JS engine has no RegExp: a page that contains one fails to install
// with DevEco Assistant error 34 «Internal error» (bisected on WATCH FIT 4 Pro, 2026-12-10).
const ROOTS = ['../watch/entry/src/main/js/', '../watch-boxes/entry/src/main/js/', '../watch-build/entry/src/main/js/'].map((r) => new URL(r, import.meta.url).pathname);

function jsFiles(dir) {
  return readdirSync(dir).flatMap((n) => {
    const p = join(dir, n);
    return statSync(p).isDirectory() ? jsFiles(p) : p.endsWith('.js') ? [p] : [];
  });
}

function stripComments(src) {
  return src.replace(/\/\*[\s\S]*?\*\//g, '').replace(/(^|[^:'"])\/\/.*$/gm, '$1');
}

const REGEX_LITERAL = /(^|[=(,:!&|?;{}\[]|return)\s*\/(?![/*])(\\.|[^/\n])+\/[gimsuy]*/m;

test('watch JS uses no regular expressions (lite engine lacks RegExp)', () => {
  const files = ROOTS.flatMap(jsFiles);
  assert.ok(files.length > 5);
  for (const f of files) {
    const src = stripComments(readFileSync(f, 'utf8'));
    assert.ok(!REGEX_LITERAL.test(src), `regex literal in ${f}`);
    assert.ok(!/\bRegExp\b/.test(src), `RegExp in ${f}`);
  }
});

// The lite loader sets options.render = <template function> and options.styleSheet,
// silently replacing a page method of the same name (blank page, TypeError at runtime).
const RESERVED_PAGE_KEYS = ['render', 'styleSheet'];
export function reservedKeysIn(src) {
  return RESERVED_PAGE_KEYS.filter((k) => new RegExp(`^\\s+${k}\\s*(\\(|:)`, 'm').test(src));
}

test('watch pages do not define loader-reserved keys (render, styleSheet)', () => {
  const pages = ROOTS.flatMap((r) => jsFiles(join(r, 'MainAbility/pages')));
  assert.ok(pages.length > 0);
  for (const f of pages) assert.deepEqual(reservedKeysIn(stripComments(readFileSync(f, 'utf8'))), [], f);
  assert.deepEqual(reservedKeysIn('export default {\n    render() {}\n};'), ['render']);
});

// The watch's «Ремонти» crashed on the money page: Number.prototype.toFixed is missing on the lite engine (2026-12-20).
test('watch JS calls no toFixed', () => {
  for (const f of ROOTS.flatMap(jsFiles)) assert.ok(!/\.toFixed\(/.test(stripComments(readFileSync(f, 'utf8'))), `toFixed in ${f}`);
});
