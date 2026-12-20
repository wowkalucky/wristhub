import test from 'node:test';
import assert from 'node:assert/strict';
import { buildPage, money, days, go, footer, COLORS } from '../watch-build/entry/src/main/js/MainAbility/common/buildview.js';

const reply = {
  o: 'Квартира', st: [2, 2, 1, 0], sg: [[100, 100], [100, 80], [40, 10], [0, 0]], m2u: 400, paid: 1240000, com: 30000, exp: 0, fc: 1270000, usd: 30500, fcu: 31600, m2: [15700, 16100],
  tm: { f: '2023-12-15', t: '2024-10-31', n: 322, e: 322, lg: [['Меблі й кухня', 62], ['Стяжка', 106]] },
  next: [{ d: 'гру', t: 'Стяжка', k: 31000, a: true }, { d: '15.01', t: 'Меблі', k: 800, a: false }],
};

test('money and days', () => {
  assert.equal(money(1234567), '1,23 млн'); assert.equal(money(40000), '40 000'); assert.equal(money(800), '800');
  assert.equal(days(1), '1 день'); assert.equal(days(62), '62 дні'); assert.equal(days(106), '106 днів'); assert.equal(days(12), '12 днів');
});

test('home: two-lane ring per stage (orange progress outside, green paid inside); $ per m² now, $ total, end month', () => {
  const v = buildPage(reply, 'home');
  assert.equal(v.ring.length, 4);
  const s1 = v.ring[1];
  const span = (arcs) => arcs.reduce((t, [a, b]) => t + (b - a), 0);
  assert.ok(Math.abs(span(s1.progress) - span(s1.track)) < 1e-9, 'done: full orange');
  assert.ok(Math.abs(span(s1.paid) - 0.8 * span(s1.track)) < 1e-9, '80% paid');
  assert.deepEqual(v.ring[3].progress, []); assert.deepEqual(v.ring[3].paid, []);
  assert.deepEqual([v.a, v.b, v.c], ['$ 400 за м²', '$ 31 600', 'жов 2024']);
  assert.equal(v.frame, true); assert.equal(v.icons, true); assert.equal(v.over, false);
  assert.equal(buildPage(Object.assign({}, reply, { ob: true }), 'home').over, true);
});

test('stages: the ring, done / all', () => {
  const v = buildPage(reply, 'stages');
  assert.equal(v.ring.length, 4); assert.equal(v.frame, false);
  assert.equal(v.b, '60%'); assert.equal(v.c, '2/4 етапів'); // (100 + 100 + 40 + 0) / 4 assert.equal(v.back, 'right');
  v.ring.forEach((s) => s.track.concat(s.progress, s.paid).forEach(([a, b]) => assert.ok(a >= 0 && b <= 2 * Math.PI + 1e-9 && b > a)));
});

test('money: paid, $, forecast, bar, per m²', () => {
  const v = buildPage(reply, 'money');
  assert.deepEqual([v.a, v.b, v.c, v.d, v.e], ['сплачено', '1,24 млн', 'грн · $ 30 500', 'прогноз 1,27 млн', 'м² 15 700 → 16 100']);
  assert.ok(Math.abs(v.bar[0] + v.bar[1] + v.bar[2] - 1) < 1e-9); assert.equal(v.back, 'right'); assert.equal(v.ring, null);
});

test('time: span, days, share; the longest when finished, now/next while on', () => {
  const v = buildPage(reply, 'time');
  assert.deepEqual([v.a, v.b], ['гру 2023 → жов 2024', '322 дні']); assert.equal(v.share, 1); assert.equal(v.back, 'left');
  assert.equal(v.c, 'найдовші'); assert.deepEqual(v.rows, [['Меблі й кухня', '62 дні'], ['Стяжка', '106 днів'], ['', '']]);
  const on = buildPage(Object.assign({}, reply, { tm: { f: '2026-11-01', t: '2027-03-31', n: 151, e: 50, cur: ['Стяжка', '42'], nx: ['Плитка', '01.03'] } }), 'time');
  assert.deepEqual(on.rows, [['зараз · Стяжка', 'ще 42 дні'], ['далі · Плитка', 'з 01.03'], ['', '']]);
  assert.equal(buildPage(Object.assign({}, reply, { tm: undefined }), 'time').b, '—');
});

test('next: the first one big, the others in rows', () => {
  const v = buildPage(reply, 'next');
  assert.deepEqual([v.a, v.b, v.c], ['гру · Стяжка', '≈ 31 000', 'грн']);
  assert.deepEqual(v.rows, [['15.01 · Меблі', '800 грн'], ['', ''], ['', '']]);
  assert.equal(buildPage(Object.assign({}, reply, { next: [] }), 'next').b, 'нічого');
});

test('navigation: the page comes from the side its badge is on — swipe left for money (right badge), right for time', () => {
  assert.equal(go('home', 'left'), 'money'); assert.equal(go('home', 'right'), 'time');
  assert.equal(go('home', 'up'), 'home'); assert.equal(go('home', 'down'), 'home');
  assert.equal(go('money', 'right'), 'home'); assert.equal(go('time', 'left'), 'home');
  assert.equal(go('money', 'left'), 'money'); assert.equal(go('time', 'up'), 'time');
});

test('money() uses no toFixed (missing on the watch)', () => {
  assert.equal(money(1005000), '1,01 млн'); assert.equal(money(2000000), '2,00 млн'); assert.equal(money(1234567), '1,23 млн');
});

test('no data, off; footer carries the object', () => {
  assert.equal(buildPage(null, 'home').b, '…');
  assert.equal(buildPage({ off: true }, 'money').b, 'вимкнено');
  const f = footer(new Date(2026, 11, 20, 18, 40).getTime(), new Date(2026, 11, 20, 19, 0), '', 'Квартира');
  assert.equal(f.text, 'Квартира · 18:40');
});
