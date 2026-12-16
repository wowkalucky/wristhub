import test from 'node:test';
import assert from 'node:assert/strict';
import { createHubLink } from '../watch/entry/src/main/js/MainAbility/common/hublink.js';
import { parseMessage } from '../watch/entry/src/main/js/MainAbility/common/envelope.js';

function fakeClient(opts) {
  const c = { sent: [], listener: null };
  c.send = (text, onFail) => {
    c.sent.push(parseMessage(text));
    if (opts && opts.failSend) onFail(5);
  };
  c.onMessage = (cb) => { c.listener = cb; };
  c.reply = (id, type, payload) => c.listener(JSON.stringify({ v: 1, app: 'svitlo', id, type: type + '.res', payload }));
  return c;
}

function fakeTimer() {
  const t = { pending: [] };
  t.set = (fn, ms) => { const h = { fn, ms, live: true }; t.pending.push(h); return h; };
  t.clear = (h) => { if (h) h.live = false; };
  t.fireAll = () => t.pending.filter((h) => h.live).forEach((h) => { h.live = false; h.fn(); });
  return t;
}

test('reply is correlated by id', () => {
  const c = fakeClient(), t = fakeTimer();
  const link = createHubLink(c, t, 8000);
  let got = null;
  link.request('svitlo', 'svitlo.refresh', { x: 1 }, (p) => { got = p; }, () => assert.fail('no error'));
  const sent = c.sent[0];
  assert.equal(sent.type, 'svitlo.refresh');
  assert.deepEqual(sent.payload, { x: 1 });
  assert.equal(t.pending[0].ms, 8000);
  c.reply('999', 'svitlo.refresh', { wrong: true });
  assert.equal(got, null);
  c.reply(sent.id, 'svitlo.refresh', { ok: true });
  assert.deepEqual(got, { ok: true });
  assert.equal(t.pending[0].live, false, 'timer cleared on reply');
});

test('timeout fires once and late reply is ignored', () => {
  const c = fakeClient(), t = fakeTimer();
  const link = createHubLink(c, t, 8000);
  const errors = [];
  let replies = 0;
  link.request('svitlo', 'svitlo.refresh', {}, () => { replies++; }, (e) => errors.push(e));
  t.fireAll();
  c.reply(c.sent[0].id, 'svitlo.refresh', {});
  assert.deepEqual(errors, ['timeout']);
  assert.equal(replies, 0);
});

test('newer request supersedes older one', () => {
  const c = fakeClient(), t = fakeTimer();
  const link = createHubLink(c, t, 8000);
  const seen = [];
  link.request('svitlo', 'svitlo.refresh', {}, () => seen.push('first'), () => seen.push('first-err'));
  link.request('svitlo', 'svitlo.other', {}, () => seen.push('second'), () => seen.push('second-err'));
  assert.notEqual(c.sent[0].id, c.sent[1].id);
  c.reply(c.sent[0].id, 'svitlo.refresh', {});
  c.reply(c.sent[1].id, 'svitlo.other', {});
  assert.deepEqual(seen, ['second']);
});

test('send failure → unreachable', () => {
  const c = fakeClient({ failSend: true }), t = fakeTimer();
  const link = createHubLink(c, t, 8000);
  const errors = [];
  link.request('svitlo', 'svitlo.refresh', {}, () => assert.fail('no reply'), (e) => errors.push(e));
  t.fireAll();
  assert.deepEqual(errors, ['unreachable']);
});

test('garbage messages are ignored', () => {
  const c = fakeClient(), t = fakeTimer();
  const link = createHubLink(c, t, 8000);
  let got = 0;
  link.request('svitlo', 'svitlo.refresh', {}, () => { got++; }, () => {});
  c.listener('{nope');
  c.listener(null);
  assert.equal(got, 0);
});

test('same request while one is live is not sent again; the latest caller gets the reply', () => {
  const c = fakeClient(), t = fakeTimer();
  const link = createHubLink(c, t, 8000);
  let first = null, second = null;
  link.request('svitlo', 'svitlo.refresh', {}, (p) => { first = p; }, () => assert.fail('no error'));
  link.request('svitlo', 'svitlo.refresh', {}, (p) => { second = p; }, () => assert.fail('no error'));
  assert.equal(c.sent.length, 1, 'one message on the wire');
  c.reply(c.sent[0].id, 'svitlo.refresh', { ok: 1 });
  assert.equal(first, null);
  assert.deepEqual(second, { ok: 1 });
  link.request('svitlo', 'svitlo.refresh', {}, () => {}, () => {});
  assert.equal(c.sent.length, 2, 'after the reply a new request goes out');
});
