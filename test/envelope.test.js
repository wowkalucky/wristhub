import test from 'node:test';
import assert from 'node:assert/strict';
import { PROTOCOL, makeRequest, parseMessage, isReplyTo } from '../watch/entry/src/main/js/MainAbility/common/envelope.js';

test('protocol version', () => {
  assert.equal(PROTOCOL, 1);
});

test('request round-trip', () => {
  const text = makeRequest('svitlo', 'svitlo.refresh', { a: 1 }, '7');
  assert.equal(typeof text, 'string');
  assert.deepEqual(parseMessage(text), { v: 1, app: 'svitlo', id: '7', type: 'svitlo.refresh', payload: { a: 1 } });
});

test('missing payload becomes empty object', () => {
  assert.deepEqual(parseMessage(makeRequest('svitlo', 'ping', undefined, '1')).payload, {});
});

test('garbage and wrong shapes → null', () => {
  assert.equal(parseMessage('{bad'), null);
  assert.equal(parseMessage(''), null);
  assert.equal(parseMessage(null), null);
  assert.equal(parseMessage('42'), null);
  assert.equal(parseMessage(JSON.stringify({ v: 2, app: 'svitlo', id: '1', type: 'x', payload: {} })), null);
  assert.equal(parseMessage(JSON.stringify({ v: 1, app: 'svitlo', type: 'x', payload: {} })), null);
  assert.equal(parseMessage(JSON.stringify({ v: 1, app: 'svitlo', id: '1', payload: {} })), null);
});

test('isReplyTo matches id and .res type', () => {
  const msg = { v: 1, app: 'svitlo', id: '7', type: 'svitlo.refresh.res', payload: {} };
  assert.equal(isReplyTo(msg, '7', 'svitlo.refresh'), true);
  assert.equal(isReplyTo(msg, '8', 'svitlo.refresh'), false);
  assert.equal(isReplyTo(msg, '7', 'ping'), false);
  assert.equal(isReplyTo(null, '7', 'svitlo.refresh'), false);
});
