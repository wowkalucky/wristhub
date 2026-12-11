import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { REFRESH_MS, TIMER_MS, needsRefresh, refresh, loadCache, saveCache } from '../watch/entry/src/main/js/MainAbility/common/sync.js';

const BY_QUEUE = readFileSync(new URL('./fixtures/by-queue-6.2.json', import.meta.url), 'utf8');
const BY_ACCOUNT = readFileSync(new URL('./fixtures/by-account.json', import.meta.url), 'utf8');
const NOW = new Date(2026, 11, 2, 10, 0).getTime();
const MIN = 60 * 1000;
const QUEUE = { mode: 'queue', queue: '6.2' };
const OLD = { settings: QUEUE, schedule: { status: 'ok', queue: '6.2', updatedAt: 'x', days: [] }, fetchedAt: NOW - 3 * 60 * MIN };

// deps.hubRefresh(onReply(res), onError(code)) — res = {settings, code, body, fetchedAt, fromCache, error}
function hub(resOrError) {
  const d = { calls: 0 };
  d.hubRefresh = (onReply, onError) => {
    d.calls++;
    if (typeof resOrError === 'string') onError(resOrError); else onReply(resOrError);
  };
  return d;
}

test('constants', () => {
  assert.equal(REFRESH_MS, 15 * MIN);
  assert.equal(TIMER_MS, 60 * MIN);
});

test('needsRefresh does not depend on local settings', () => {
  assert.equal(needsRefresh({ settings: null, schedule: null, fetchedAt: null }, NOW), true);
  assert.equal(needsRefresh({ settings: QUEUE, schedule: null, fetchedAt: NOW - 14 * MIN }, NOW), false);
  assert.equal(needsRefresh({ settings: QUEUE, schedule: null, fetchedAt: NOW - 16 * MIN }, NOW), true);
});

test('success uses the hub fetchedAt and parses the schedule', () => {
  const at = NOW - 2 * MIN;
  let got;
  refresh(OLD, hub({ settings: QUEUE, code: 200, body: BY_QUEUE, fetchedAt: at, fromCache: false }), (cache, err) => { got = { cache, err }; });
  assert.equal(got.err, null);
  assert.equal(got.cache.fetchedAt, at);
  assert.equal(got.cache.schedule.days[0].date, '2026-12-02');
  assert.deepEqual(got.cache.settings, QUEUE);
});

test('account settings resolve the queue', () => {
  const acc = { mode: 'account', account: '12345678', queue: null };
  let got;
  refresh({ settings: null, schedule: null, fetchedAt: null }, hub({ settings: acc, code: 200, body: BY_ACCOUNT, fetchedAt: NOW, fromCache: false }), (cache, err) => { got = { cache, err }; });
  assert.equal(got.err, null);
  assert.equal(got.cache.settings.queue, '6.2');
});

test('hub cache hit keeps its original (old) fetchedAt so staleness shows', () => {
  const old = NOW - 5 * 60 * MIN;
  let got;
  refresh(OLD, hub({ settings: QUEUE, code: 200, body: BY_QUEUE, fetchedAt: old, fromCache: true }), (cache, err) => { got = { cache, err }; });
  assert.equal(got.err, null);
  assert.equal(got.cache.fetchedAt, old);
});

test('hub without settings → no-settings, old cache kept', () => {
  let got;
  refresh(OLD, hub({ settings: null }), (cache, err) => { got = { cache, err }; });
  assert.equal(got.err, 'no-settings');
  assert.equal(got.cache, OLD);
});

test('hub relay error (network, no cache) → network, old cache kept', () => {
  let got;
  refresh(OLD, hub({ settings: QUEUE, error: 'network' }), (cache, err) => { got = { cache, err }; });
  assert.equal(got.err, 'network');
  assert.equal(got.cache, OLD);
});

test('account not found keeps old cache', () => {
  const acc = { mode: 'account', account: '00000000', queue: null };
  let got;
  refresh(OLD, hub({ settings: acc, code: 404, body: '', fetchedAt: NOW, fromCache: false }), (cache, err) => { got = { cache, err }; });
  assert.equal(got.err, 'not-found');
  assert.equal(got.cache, OLD);
});

test('link errors (timeout/unreachable) keep old cache', () => {
  for (const e of ['timeout', 'unreachable']) {
    let got;
    refresh(OLD, hub(e), (cache, err) => { got = { cache, err }; });
    assert.equal(got.err, e);
    assert.equal(got.cache, OLD);
  }
});

test('loadCache tolerates garbage', () => {
  const empty = { settings: null, schedule: null, fetchedAt: null };
  assert.deepEqual(loadCache('{bad'), empty);
  assert.deepEqual(loadCache(null), empty);
  assert.deepEqual(loadCache(''), empty);
  assert.deepEqual(loadCache('42'), empty);
});

test('save/load round-trip', () => {
  assert.deepEqual(loadCache(saveCache(OLD)), OLD);
});

import { adopt } from '../watch/entry/src/main/js/MainAbility/common/sync.js';

test('adopt: errors and older replies never replace the current cache', () => {
  const cur = { settings: QUEUE, schedule: { status: 'ok' }, fetchedAt: NOW };
  const empty = { settings: null, schedule: null, fetchedAt: null };
  // page opened: refresh started on the empty cache, saved cache loaded meanwhile, then link error
  assert.equal(adopt(cur, empty, 'timeout'), cur);
  assert.equal(adopt(cur, null, 'unreachable'), cur);
  const older = { settings: QUEUE, schedule: { status: 'ok' }, fetchedAt: NOW - MIN };
  assert.equal(adopt(cur, older, null), cur);
  const newer = { settings: QUEUE, schedule: { status: 'ok' }, fetchedAt: NOW + MIN };
  assert.equal(adopt(cur, newer, null), newer);
  assert.equal(adopt(empty, newer, null), newer);
});
