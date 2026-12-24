import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { parseTime, parseSchedule } from '../watch/entry/src/main/js/MainAbility/common/schedule.js';

const FIXTURE_6_2 = JSON.parse(readFileSync(new URL('./fixtures/by-queue-6.2.json', import.meta.url)));

function day(date, q, slots) {
  return { eventDate: date, queues: { [q]: slots.map(([from, to]) => ({ shutdownHours: from + '-' + to, from, to, status: 1 })) }, createdAt: '01.12.2026 21:07', scheduleApprovedSince: '01.12.2026 21:07' };
}

test('parseTime handles HH:MM, 24:00 and garbage', () => {
  assert.equal(parseTime('08:30'), 510);
  assert.equal(parseTime('00:00'), 0);
  assert.equal(parseTime('24:00'), 1440);
  assert.equal(parseTime('8h'), null);
  assert.equal(parseTime('25:00'), null);
  assert.equal(parseTime('12:60'), null);
  assert.equal(parseTime(undefined), null);
});

test('parses real by-queue response', () => {
  const s = parseSchedule(FIXTURE_6_2, '6.2');
  assert.equal(s.status, 'ok');
  assert.equal(s.queue, '6.2');
  assert.equal(s.updatedAt, '01.12.2026 21:07');
  assert.deepEqual(s.days, [{ date: '2026-12-02', outages: [{ from: 480, to: 630 }, { from: 990, to: 1200 }] }]);
});

test('accepts search-shaped object', () => {
  const s = parseSchedule({ current: { queue: '6', subQueue: '2', hasQueue: 'yes' }, schedule: FIXTURE_6_2 }, '6.2');
  assert.equal(s.status, 'ok');
  assert.deepEqual(s.days[0].outages, [{ from: 480, to: 630 }, { from: 990, to: 1200 }]);
});

test('slot crossing midnight splits onto next day', () => {
  const s = parseSchedule([day('02.12.2026', '6.2', [['22:00', '02:00']])], '6.2');
  assert.deepEqual(s.days, [
    { date: '2026-12-02', outages: [{ from: 1320, to: 1440 }] },
    { date: '2026-12-03', outages: [{ from: 0, to: 120 }] },
  ]);
});

test('carried-over part merges with next day listed in response', () => {
  const s = parseSchedule([
    day('31.12.2026', '6.2', [['23:00', '01:00']]),
    day('01.01.2027', '6.2', [['08:00', '09:00']]),
  ], '6.2');
  assert.deepEqual(s.days, [
    { date: '2026-12-31', outages: [{ from: 1380, to: 1440 }] },
    { date: '2027-01-01', outages: [{ from: 0, to: 60 }, { from: 480, to: 540 }] },
  ]);
});

test('24:00 is end of day', () => {
  const s = parseSchedule([day('02.12.2026', '6.2', [['20:00', '24:00']])], '6.2');
  assert.deepEqual(s.days[0].outages, [{ from: 1200, to: 1440 }]);
});

test('date present but queue has empty list → ok with no outages', () => {
  const s = parseSchedule([day('02.12.2026', '6.2', [])], '6.2');
  assert.equal(s.status, 'ok');
  assert.deepEqual(s.days, [{ date: '2026-12-02', outages: [] }]);
});

test('queue key missing from response → nodata', () => {
  const s = parseSchedule([day('02.12.2026', '5.1', [['08:00', '10:00']])], '6.2');
  assert.equal(s.status, 'nodata');
  assert.deepEqual(s.days, []);
});

test('empty array → ok, nothing published', () => {
  const s = parseSchedule([], '6.2');
  assert.equal(s.status, 'ok'); assert.equal(s.unpublished, true); assert.deepEqual(s.days, []);
  assert.equal(parseSchedule({ schedule: [] }, '6.2').unpublished, true);
});

test('null or no schedule → nodata', () => {
  assert.equal(parseSchedule(null, '6.2').status, 'nodata');
  assert.equal(parseSchedule({ current: {} }, '6.2').status, 'nodata');
});

test('garbage time → nodata', () => {
  assert.equal(parseSchedule([day('02.12.2026', '6.2', [['8h', '10:00']])], '6.2').status, 'nodata');
  assert.equal(parseSchedule([day('2.12', '6.2', [['08:00', '10:00']])], '6.2').status, 'nodata');
});

test('overlapping/unsorted slots are sorted and merged', () => {
  const s = parseSchedule([day('02.12.2026', '6.2', [['16:00', '18:00'], ['08:00', '10:00'], ['09:00', '11:00'], ['18:00', '19:00']])], '6.2');
  assert.deepEqual(s.days[0].outages, [{ from: 480, to: 660 }, { from: 960, to: 1140 }]);
});

test('parseTime: one-digit hours, strict shape', () => {
  assert.equal(parseTime('8:05'), 485);
  assert.equal(parseTime('23:59'), 1439);
  assert.equal(parseTime('08:3'), null);
  assert.equal(parseTime('0a:00'), null);
  assert.equal(parseTime(' 08:30'), null);
  assert.equal(parseTime('108:30'), null);
  assert.equal(parseTime('-1:30'), null);
  assert.equal(parseTime('24:01'), null);
});

test('parseSchedule: malformed eventDate → nodata', () => {
  for (const d of ['2.12.2026', '02-12-2026', '02.12.26', 'aa.bb.cccc']) {
    const s = parseSchedule([{ eventDate: d, queues: { '6.2': [] } }], '6.2');
    assert.equal(s.status, 'nodata', d);
  }
});
