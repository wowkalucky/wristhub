import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { buildView, COLORS } from '../watch/entry/src/main/js/MainAbility/common/view.js';
import { parseSchedule } from '../watch/entry/src/main/js/MainAbility/common/schedule.js';
import { minToRad } from '../watch/entry/src/main/js/MainAbility/common/ring.js';

const SCHED = parseSchedule(JSON.parse(readFileSync(new URL('./fixtures/by-queue-6.2.json', import.meta.url), 'utf8')), '6.2');
// fixture: 2026-12-02, outages 08:00–10:30 (480–630) and 16:30–20:00 (990–1200)
const at = (h, m) => new Date(2026, 11, 2, h, m);
const cache = (fetchedAt) => ({ settings: { mode: 'queue', queue: '6.2' }, schedule: SCHED, fetchedAt });

test('power on: amber bulb, past outage dimmed, next one bright, now marker', () => {
  const now = at(11, 20);
  const v = buildView(cache(at(11, 5).getTime()), now, 0, null);
  assert.equal(v.bulb, 'on');
  assert.equal(v.stateText, 'світло є');
  assert.equal(v.line1, 'Черга 6.2 · наступне: 16:30');
  assert.equal(v.line2, 'оновлено 11:05');
  assert.deepEqual(v.arcs, [
    { start: minToRad(480), end: minToRad(630), color: COLORS.past },
    { start: minToRad(990), end: minToRad(1200), color: COLORS.outage },
  ]);
  assert.equal(v.now, minToRad(680));
});

test('power off: current outage split at now', () => {
  const v = buildView(cache(at(17, 31).getTime()), at(17, 40), 0, null);
  assert.equal(v.bulb, 'off');
  assert.equal(v.stateText, 'немає світла');
  assert.equal(v.line1, 'Черга 6.2 · увімкнуть: 20:00');
  assert.deepEqual(v.arcs.slice(1), [
    { start: minToRad(990), end: minToRad(1060), color: COLORS.past },
    { start: minToRad(1060), end: minToRad(1200), color: COLORS.outage },
  ]);
});

test('stale: unknown bulb, grey arcs, no now marker, link error noted', () => {
  const v = buildView(cache(at(8, 0).getTime()), at(15, 0), 0, 'timeout');
  assert.equal(v.bulb, 'unknown');
  assert.equal(v.stateText, 'стан невідомий');
  assert.equal(v.now, null);
  assert.ok(v.arcs.every((a) => a.color === COLORS.grey));
  assert.equal(v.line2, 'оновлено 08:00 · немає зв’язку');
  assert.equal(v.line2Color, COLORS.warn);
});

test('tomorrow view: no bulb, no marker, summary of tomorrow', () => {
  const tomorrowSched = { ...SCHED, days: [...SCHED.days, { date: '2026-12-03', outages: [{ from: 0, to: 150 }, { from: 720, to: 960 }] }] };
  const v = buildView({ settings: { mode: 'queue', queue: '6.2' }, schedule: tomorrowSched, fetchedAt: at(11, 0).getTime() }, at(11, 20), 1, null);
  assert.equal(v.bulb, 'none');
  assert.equal(v.stateText, 'завтра');
  assert.equal(v.now, null);
  assert.equal(v.line1, 'Черга 6.2 · завтра 03.12');
  assert.equal(v.line2, 'перше: 00:00–02:30');
  assert.equal(v.arcs.length, 2);
});

test('tomorrow without data', () => {
  const v = buildView(cache(at(11, 0).getTime()), at(11, 20), 1, null);
  assert.equal(v.line2, 'розкладу ще немає');
  assert.deepEqual(v.arcs, []);
});

test('setup: no settings anywhere, or hub says no-settings', () => {
  const empty = { settings: null, schedule: null, fetchedAt: null };
  for (const v of [buildView(empty, at(11, 0), 0, null), buildView(cache(at(11, 0).getTime()), at(11, 5), 0, 'no-settings')]) {
    assert.equal(v.bulb, 'unknown');
    assert.equal(v.stateText, 'немає налаштувань');
    assert.equal(v.line1, 'Налаштуй у WristHub');
    assert.deepEqual(v.arcs, []);
  }
});

test('empty cache while first refresh runs', () => {
  const v = buildView({ settings: null, schedule: null, fetchedAt: null }, at(11, 0), 0, 'loading');
  assert.equal(v.stateText, 'оновлюю…');
});

test('empty cache and phone unreachable → no link, not setup', () => {
  for (const e of ['timeout', 'unreachable']) {
    const v = buildView({ settings: null, schedule: null, fetchedAt: null }, at(11, 0), 0, e);
    assert.equal(v.stateText, 'немає зв’язку');
    assert.equal(v.line1, 'Відкрий WristHub на телефоні');
    assert.equal(v.bulb, 'unknown');
  }
});

test('tomorrow from a stale cache is marked, never a confident "no outages"', () => {
  const tomorrowEmpty = { ...SCHED, days: [...SCHED.days, { date: '2026-12-03', outages: [] }] };
  const v = buildView({ settings: { mode: 'queue', queue: '6.2' }, schedule: tomorrowEmpty, fetchedAt: at(8, 0).getTime() }, at(15, 0), 1, null);
  assert.notEqual(v.line2, 'відключень не заплановано');
  assert.equal(v.line2, 'оновлено 08:00 · дані застарілі');
  assert.equal(v.line2Color, COLORS.warn);
  assert.ok(v.arcs.every((a) => a.color === COLORS.grey));
});

test('day without outages: whole ring in the main green', () => {
  const free = { settings: { mode: 'queue', queue: '6.2' }, fetchedAt: at(9, 55).getTime(),
    schedule: { status: 'ok', queue: '6.2', days: [{ date: '2026-12-02', outages: [] }, { date: '2026-12-03', outages: [] }] } };
  assert.equal(buildView(free, at(10, 0), 0, null).track, COLORS.free);
  assert.equal(buildView(free, at(10, 0), 1, null).track, COLORS.free);
  assert.equal(buildView(cache(at(11, 5).getTime()), at(11, 20), 0, null).track, COLORS.track);
  assert.equal(buildView({ ...free, fetchedAt: at(6, 0).getTime() }, at(10, 0), 1, null).track, COLORS.trackDim);
});

test('nothing published: no bulb, calm green ring, says so', () => {
  const now = new Date(2026, 11, 24, 12, 0);
  const v = buildView({ settings: { mode: 'queue', queue: '6.2' }, schedule: parseSchedule([], '6.2'), fetchedAt: now.getTime() - 60000 }, now, 0, null);
  assert.equal(v.bulb, 'none'); assert.equal(v.stateText, 'без відключень');
  assert.equal(v.line1, 'Графіків відключень не публікують'); assert.equal(v.track, COLORS.free);
  const t = buildView({ settings: { mode: 'queue', queue: '6.2' }, schedule: parseSchedule([], '6.2'), fetchedAt: now.getTime() - 60000 }, now, 1, null);
  assert.equal(t.line2, 'графіків не публікують');
});
