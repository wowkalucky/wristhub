import test from 'node:test';
import assert from 'node:assert/strict';
import { minToRad, outageArcs, hhmm, statusLine, updatedLine } from '../watch/entry/src/main/js/MainAbility/common/ring.js';

const close = (a, b) => assert.ok(Math.abs(a - b) < 1e-9, a + ' != ' + b);
const D2 = { date: '2026-12-02', outages: [{ from: 480, to: 630 }, { from: 990, to: 1200 }] };
const st = (kind, reason, next) => ({ kind, reason, next, today: D2 });

test('minToRad: 00:00 top, clockwise', () => {
  close(minToRad(0), -Math.PI / 2);
  close(minToRad(360), 0);
  close(minToRad(720), Math.PI / 2);
  close(minToRad(1440), 3 * Math.PI / 2);
});

test('outageArcs for 6.2 fixture', () => {
  const arcs = outageArcs(D2);
  assert.equal(arcs.length, 2);
  close(arcs[0].start, minToRad(480));
  close(arcs[0].end, minToRad(630));
  close(arcs[1].end, minToRad(1200));
  assert.deepEqual(outageArcs(null), []);
});

test('hhmm', () => {
  assert.equal(hhmm(510), '08:30');
  assert.equal(hhmm(0), '00:00');
  assert.equal(hhmm(1440), '24:00');
  assert.equal(hhmm(1200), '20:00');
});

test('statusLine variants (exact copy)', () => {
  assert.equal(statusLine('6.2', st('on', null, { atMin: 990, dayOffset: 0, toOn: false })), 'Черга 6.2 · наступне: 16:30');
  assert.equal(statusLine('6.2', st('off', null, { atMin: 630, dayOffset: 0, toOn: true })), 'Черга 6.2 · увімкнуть: 10:30');
  assert.equal(statusLine('6.2', st('on', null, { atMin: 480, dayOffset: 1, toOn: false })), 'Черга 6.2 · наступне: завтра 08:00');
  assert.equal(statusLine('6.2', st('on', null, null)), 'Черга 6.2');
  assert.equal(statusLine('6.2', st('on', 'empty', null)), 'відключень не заплановано');
  assert.equal(statusLine('6.2', st('unknown', 'nodata', null)), 'немає даних');
  assert.equal(statusLine('6.2', st('unknown', 'no-today', null)), 'немає даних');
  assert.equal(statusLine('6.2', st('unknown', 'stale', null)), 'Черга 6.2');
});

test('updatedLine', () => {
  const t = new Date(2026, 11, 2, 9, 46).getTime();
  assert.equal(updatedLine(t, new Date(2026, 11, 2, 10, 0)), 'оновлено 09:46');
  assert.equal(updatedLine(t, new Date(2026, 11, 3, 8, 0)), 'оновлено 02.12 09:46');
  assert.equal(updatedLine(null, new Date(2026, 11, 2, 10, 0)), 'немає даних');
});

test('power returns at midnight reads 00:00, not 24:00', () => {
  const line = statusLine('6.2', { kind: 'off', reason: null, next: { atMin: 1440, dayOffset: 0, toOn: true } });
  assert.equal(line, 'Черга 6.2 · увімкнуть: 00:00');
});
