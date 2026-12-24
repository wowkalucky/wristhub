import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { handleScheduleResponse } from '../watch/entry/src/main/js/MainAbility/common/api.js';

const read = (f) => readFileSync(new URL('./fixtures/' + f, import.meta.url), 'utf8');
const BY_QUEUE = read('by-queue-6.2.json');
const BY_ACCOUNT = read('by-account.json');




test('queue response → schedule', () => {
  const r = handleScheduleResponse({ mode: 'queue', queue: '6.2' }, 200, BY_QUEUE);
  assert.equal(r.ok, true);
  assert.deepEqual(r.settings, { mode: 'queue', queue: '6.2' });
  assert.equal(r.schedule.days.length, 1);
});

test('account response fills queue', () => {
  const settings = { mode: 'account', account: '12345678', queue: null };
  const r = handleScheduleResponse(settings, 200, BY_ACCOUNT);
  assert.equal(r.ok, true);
  assert.equal(r.settings.queue, '6.2');
  assert.equal(r.settings.account, '12345678');
  assert.equal(r.schedule.queue, '6.2');
  assert.equal(r.schedule.days.length, 1);
  assert.equal(settings.queue, null, 'input settings are not mutated');
});

test('account not found: 204, 404, hasQueue no', () => {
  const s = { mode: 'account', account: '00000000', queue: null };
  assert.deepEqual(handleScheduleResponse(s, 204, ''), { ok: false, error: 'not-found' });
  assert.deepEqual(handleScheduleResponse(s, 404, ''), { ok: false, error: 'not-found' });
  const no = JSON.stringify({ current: { queue: null, subQueue: null, hasQueue: 'no' }, schedule: [] });
  assert.deepEqual(handleScheduleResponse(s, 200, no), { ok: false, error: 'not-found' });
});

test('server error and bad body', () => {
  const s = { mode: 'queue', queue: '6.2' };
  assert.deepEqual(handleScheduleResponse(s, 500, ''), { ok: false, error: 'http' });
  assert.deepEqual(handleScheduleResponse(s, 200, '<html>'), { ok: false, error: 'parse' });
});



test('a body that parses to no usable schedule is an error, not new data', () => {
  const r = handleScheduleResponse({ mode: 'queue', queue: '6.2' }, 200, JSON.stringify([{ eventDate: '02.12.2026', queues: { '6.2': [{ from: '8h', to: '10:00' }] } }]));
  assert.equal(r.ok, false);
  assert.equal(r.error, 'nodata');
});

test('an empty answer is new data: nothing published', () => {
  const r = handleScheduleResponse({ mode: 'queue', queue: '6.2' }, 200, '[]');
  assert.equal(r.ok, true);
  assert.equal(r.schedule.unpublished, true);
});
