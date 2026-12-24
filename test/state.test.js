import test from 'node:test';
import assert from 'node:assert/strict';
import { computeState, dateKey, STALE_MS } from '../watch/entry/src/main/js/MainAbility/common/state.js';
import { statusLine } from '../watch/entry/src/main/js/MainAbility/common/ring.js';

const at = (d, h, m) => new Date(2026, 11, d, h, m);
const sched = (days) => ({ status: 'ok', queue: '6.2', updatedAt: '01.12.2026 21:07', days });
const D2 = { date: '2026-12-02', outages: [{ from: 480, to: 630 }, { from: 990, to: 1200 }] };
const fresh = (now) => now.getTime() - 60 * 1000;

test('dateKey is local YYYY-MM-DD', () => {
  assert.equal(dateKey(at(2, 0, 5)), '2026-12-02');
});

test('09:00 inside 08:00-10:30 → off, next 10:30 toOn', () => {
  const now = at(2, 9, 0);
  const s = computeState(sched([D2]), now, fresh(now));
  assert.equal(s.kind, 'off');
  assert.equal(s.reason, null);
  assert.deepEqual(s.next, { atMin: 630, dayOffset: 0, toOn: true });
  assert.deepEqual(s.today, D2);
});

test('11:00 → on, next 16:30 toOn=false', () => {
  const now = at(2, 11, 0);
  const s = computeState(sched([D2]), now, fresh(now));
  assert.equal(s.kind, 'on');
  assert.deepEqual(s.next, { atMin: 990, dayOffset: 0, toOn: false });
});

test('10:30 exactly → on (end is exclusive)', () => {
  const now = at(2, 10, 30);
  assert.equal(computeState(sched([D2]), now, fresh(now)).kind, 'on');
});

test('21:00 after last slot, no tomorrow → on, next null', () => {
  const now = at(2, 21, 0);
  const s = computeState(sched([D2]), now, fresh(now));
  assert.equal(s.kind, 'on');
  assert.equal(s.next, null);
});

test('21:00 with tomorrow 08:00 → next tomorrow', () => {
  const now = at(2, 21, 0);
  const s = computeState(sched([D2, { date: '2026-12-03', outages: [{ from: 480, to: 600 }] }]), now, fresh(now));
  assert.deepEqual(s.next, { atMin: 480, dayOffset: 1, toOn: false });
});

test('01:00 on 03.12 inside carried-over 22:00-02:00 → off', () => {
  const now = at(3, 1, 0);
  const s = computeState(sched([
    { date: '2026-12-02', outages: [{ from: 1320, to: 1440 }] },
    { date: '2026-12-03', outages: [{ from: 0, to: 120 }] },
  ]), now, fresh(now));
  assert.equal(s.kind, 'off');
  assert.deepEqual(s.next, { atMin: 120, dayOffset: 0, toOn: true });
});

test('outage ending 24:00 continuing tomorrow 00:00-01:00 → next is 01:00 tomorrow', () => {
  const now = at(2, 23, 0);
  const s = computeState(sched([
    { date: '2026-12-02', outages: [{ from: 1320, to: 1440 }] },
    { date: '2026-12-03', outages: [{ from: 0, to: 60 }] },
  ]), now, fresh(now));
  assert.equal(s.kind, 'off');
  assert.deepEqual(s.next, { atMin: 60, dayOffset: 1, toOn: true });
});

test('outage ending 24:00 without tomorrow data → next 24:00 today', () => {
  const now = at(2, 23, 0);
  const s = computeState(sched([{ date: '2026-12-02', outages: [{ from: 1320, to: 1440 }] }]), now, fresh(now));
  assert.deepEqual(s.next, { atMin: 1440, dayOffset: 0, toOn: true });
});

test('fetchedAt 2h01m ago → unknown/stale', () => {
  const now = at(2, 9, 0);
  const s = computeState(sched([D2]), now, now.getTime() - STALE_MS - 60 * 1000);
  assert.equal(s.kind, 'unknown');
  assert.equal(s.reason, 'stale');
  assert.deepEqual(s.today, D2);
});

test('fetchedAt 1h59m ago → not stale', () => {
  const now = at(2, 9, 0);
  assert.equal(computeState(sched([D2]), now, now.getTime() - STALE_MS + 60 * 1000).kind, 'off');
});

test('fetchedAt null → unknown/stale', () => {
  assert.equal(computeState(sched([D2]), at(2, 9, 0), null).reason, 'stale');
});

test('cache has only 01.12, now 02.12 → unknown/no-today', () => {
  const now = at(2, 9, 0);
  const s = computeState(sched([{ date: '2026-12-01', outages: [] }]), now, fresh(now));
  assert.equal(s.kind, 'unknown');
  assert.equal(s.reason, 'no-today');
  assert.equal(s.today, null);
});

test('schedule.status nodata → unknown/nodata', () => {
  const now = at(2, 9, 0);
  const s = computeState({ status: 'nodata', queue: '6.2', updatedAt: null, days: [] }, now, fresh(now));
  assert.equal(s.kind, 'unknown');
  assert.equal(s.reason, 'nodata');
});

test('today with no outages → on/empty', () => {
  const now = at(2, 9, 0);
  const s = computeState(sched([{ date: '2026-12-02', outages: [] }]), now, fresh(now));
  assert.equal(s.kind, 'on');
  assert.equal(s.reason, 'empty');
  assert.equal(s.next, null);
});

test('null schedule → unknown/nodata', () => {
  const s = computeState(null, at(2, 9, 0), null);
  assert.equal(s.kind, 'unknown');
  assert.equal(s.reason, 'nodata');
});

test('nothing published, fresh → none/unpublished', () => {
  const now = new Date(2026, 11, 24, 12, 0);
  const s = computeState({ status: 'ok', queue: '6.2', days: [], unpublished: true }, now, now.getTime() - 60000);
  assert.equal(s.kind, 'none'); assert.equal(s.reason, 'unpublished');
  assert.equal(statusLine('6.2', s), 'Графіків відключень не публікують');
});

test('nothing published but old → unknown/stale', () => {
  const now = new Date(2026, 11, 24, 12, 0);
  assert.equal(computeState({ status: 'ok', queue: '6.2', days: [], unpublished: true }, now, now.getTime() - 3 * 3600000).reason, 'stale');
});
