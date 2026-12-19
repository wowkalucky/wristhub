import test from 'node:test';
import assert from 'node:assert/strict';
import { buildBoxes, COLORS, nextIndex, footer } from '../watch-boxes/entry/src/main/js/MainAbility/common/boxview.js';

const open = {
  now: '2027-01', n: 2,
  months: [
    { m: '2026-11', k: 42, b: ['1', '2'], x: ['2'] },
    { m: '2026-12', b: ['1', '2'], x: ['1', '2'] },
  ],
};

test('month with kWh: a sector per box, green distributed, accent not; total and month in the middle', () => {
  const v = buildBoxes(open, 0);
  assert.equal(v.kind, 'ring');
  assert.deepEqual(v.segments.map((s) => [s.label, s.color]), [['1', COLORS.ok], ['2', COLORS.accent]]);
  assert.equal(v.center, '42'); assert.equal(v.centerColor, COLORS.text); assert.equal(v.sub, 'лис');
  assert.ok(Math.abs(v.segments[0].start + Math.PI / 2) < 0.05, 'first sector starts at the top');
  assert.ok(v.segments[0].end < v.segments[1].start, 'a gap between sectors');
  assert.equal(v.count, 2); assert.equal(v.index, 0);
});

test('month without kWh: plain ring, accent «?» and the month', () => {
  const v = buildBoxes(open, 1);
  assert.equal(v.kind, 'wait'); assert.deepEqual(v.segments, []);
  assert.equal(v.center, '?'); assert.equal(v.centerColor, COLORS.accent); assert.equal(v.sub, 'гру');
});

test('everything closed: every box green without numbers, ✓ and the current month', () => {
  const v = buildBoxes({ now: '2026-12', n: 5, months: [] }, 0);
  assert.equal(v.kind, 'done'); assert.equal(v.segments.length, 5);
  assert.ok(v.segments.every((s) => s.color === COLORS.ok && s.label === ''));
  assert.equal(v.center, ''); assert.equal(v.check, true, 'the watch font has no ✓: drawn on the canvas'); assert.equal(v.sub, 'гру');
});

test('switched off in Lab and no data yet', () => {
  assert.equal(buildBoxes({ off: true }, 0).kind, 'off');
  const none = buildBoxes(null, 0);
  assert.equal(none.kind, 'none'); assert.equal(none.center, '…');
});

test('index is kept within the open months; swipes step and stop at the ends', () => {
  assert.equal(buildBoxes(open, 7).index, 1);
  assert.equal(nextIndex(0, 2, 'left'), 1);
  assert.equal(nextIndex(1, 2, 'left'), 1);
  assert.equal(nextIndex(1, 2, 'right'), 0);
  assert.equal(nextIndex(0, 2, 'up'), 0);
});

test('label sits in the middle of its sector, on the ring', () => {
  const v = buildBoxes({ now: '2026-12', n: 4, months: [{ m: '2026-11', k: 1, b: ['1', '2', '3', '4'], x: [] }] }, 0);
  const s = v.segments[0];
  assert.ok(Math.abs(s.mid - (s.start + s.end) / 2) < 1e-9);
});

test('the lite canvas drops arcs with negative angles: every arc lies within 0..2π, a sector over 3 o\'clock is split', () => {
  for (const n of [1, 2, 3, 4, 5, 7, 12]) {
    const b = Array.from({ length: n }, (_, i) => String(i + 1));
    const v = buildBoxes({ now: '2026-12', n, months: [{ m: '2026-11', k: 1, b, x: [] }] }, 0);
    let total = 0;
    for (const s of v.segments) {
      assert.ok(s.arcs.length >= 1 && s.arcs.length <= 2);
      for (const [a, e] of s.arcs) {
        assert.ok(a >= 0 && e <= 2 * Math.PI + 1e-9 && a < e, `n=${n}: ${a}..${e}`);
        total += e - a;
      }
    }
    assert.ok(Math.abs(total - (2 * Math.PI - n * 0.05)) < 1e-6, `n=${n}: covered ${total}`);
  }
});

test('footer: when the data came, and whether the phone answers now', () => {
  const now = new Date(2026, 11, 19, 13, 45);
  assert.deepEqual(footer(new Date(2026, 11, 19, 13, 40).getTime(), now, ''), { text: 'оновлено 13:40', warn: false });
  assert.deepEqual(footer(new Date(2026, 11, 18, 23, 4).getTime(), now, ''), { text: 'оновлено 18.12 23:04', warn: false });
  assert.deepEqual(footer(new Date(2026, 11, 19, 9, 5).getTime(), now, 'немає зв\'язку'), { text: 'оновлено 09:05 · немає зв\'язку', warn: true });
  assert.deepEqual(footer(null, now, ''), { text: '', warn: false });
  assert.deepEqual(footer(null, now, 'немає зв\'язку'), { text: 'немає зв\'язку', warn: true });
});
