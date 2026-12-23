// «Будови» on the watch, from the hub's remonty.state reply. ES2015 subset only.
//   reply = {off: true} | {o, st: [2|1|0], paid, com, exp, fc, usd, fcu?, m2?: [now, fc], tm?: {f, t, n, e, cur?, nx?, lg?}, next: [{d, t, k, a}]}
// Every page fills the same fixed text slots a…e and three rows (the lite engine does not refresh hidden or
// re-created texts reliably); the ring, bars and icons are drawn on the canvas.

export var COLORS = { ok: '#4CC38A', accent: '#FF7A1A', track: '#2A2E35', text: '#F2F4F7', muted: '#9AA4AF', grey: '#5C6670' };

var SHORT = ['січ', 'лют', 'бер', 'кві', 'тра', 'чер', 'лип', 'сер', 'вер', 'жов', 'лис', 'гру'];
var GAP = 0.05;
var TAU = 2 * Math.PI;

// The lite canvas draws nothing for a negative angle: keep arcs within 0..2π, split at 3 o'clock.
function arcs(start, end) {
  var a = start % TAU;
  if (a < 0) a += TAU;
  var e = a + (end - start);
  if (e <= TAU) return [[a, e]];
  return [[a, TAU], [0, e - TAU]];
}

function group(n) {
  var s = String(Math.round(n));
  var out = '';
  for (var i = 0; i < s.length; i++) {
    if (i > 0 && (s.length - i) % 3 === 0) out += ' ';
    out += s.charAt(i);
  }
  return out;
}

// «1,23 млн», «40 000», «800».
export function money(v) {
  if (Math.abs(v) >= 1000000) {
    // No toFixed on the watch: two decimals by hand.
    var c = Math.round(v / 10000);
    var frac = c % 100;
    return Math.floor(c / 100) + ',' + (frac < 10 ? '0' : '') + frac + ' млн';
  }
  return group(v);
}

// «1 день», «2 дні», «5 днів».
export function days(n) {
  var w = n % 10 === 1 && n % 100 !== 11 ? 'день' : n % 10 >= 2 && n % 10 <= 4 && (n % 100 < 12 || n % 100 > 14) ? 'дні' : 'днів';
  return n + ' ' + w;
}

function ym(d) {
  return SHORT[parseInt(d.substring(5, 7), 10) - 1] + ' ' + d.substring(0, 4);
}

// Home in the middle; a page comes in from the side its badge is on: swipe left for money (₴ on the right),
// right for time (⌛ on the left); the opposite swipe comes back. «Етапи» and «Далі» are off for now.
var FROM_HOME = { left: 'money', right: 'time' };
var BACK = { money: 'right', time: 'left' };
export function go(page, direction) {
  if (page === 'home') return FROM_HOME[direction] || 'home';
  return BACK[page] === direction ? 'home' : page;
}

function blank(page) {
  return { page: page, a: '', b: '', c: '', d: '', e: '', rows: [['', ''], ['', ''], ['', '']], ring: null, bar: null, share: -1,
    icons: page === 'home', frame: false, over: false, back: BACK[page] || '' };
}

// One sector per stage, clockwise from the top, in two lanes: progress (orange, outside) and paid (green, inside),
// each filling its share of the sector. [sg] = [[progress %, paid %]]; older replies have only states [st].
function ring(st, sg) {
  var out = [];
  var sweep = TAU / st.length;
  for (var i = 0; i < st.length; i++) {
    var start = -Math.PI / 2 + i * sweep + GAP / 2;
    var len = sweep - GAP;
    var p = sg && sg[i] ? sg[i][0] / 100 : st[i] === 2 ? 1 : 0;
    var q = sg && sg[i] ? sg[i][1] / 100 : 0;
    out.push({ track: arcs(start, start + len), progress: p > 0 ? arcs(start, start + len * Math.min(1, p)) : [],
      paid: q > 0 ? arcs(start, start + len * Math.min(1, q)) : [] });
  }
  return out;
}

export function buildPage(reply, page) {
  page = page || 'home';
  var v = blank(page);
  if (!reply) { v.b = '…'; v.c = 'немає даних'; return v; }
  if (reply.off) { v.b = 'вимкнено'; v.c = 'у WristHub'; return v; }
  var st = reply.st || [];
  if (page === 'home') {
    // As sketched: $ per m² now (small), the expected total in $ framed in orange, the month it should end.
    v.ring = st.length ? ring(st, reply.sg) : [];
    v.a = typeof reply.m2u === 'number' ? '$ ' + group(reply.m2u) + ' за м²' : '';
    v.b = typeof reply.fcu === 'number' ? '$ ' + group(reply.fcu) : money(reply.fc || 0) + ' грн';
    v.c = reply.tm ? ym(reply.tm.t) : '';
    v.frame = true;
    v.over = !!reply.ob; // green within the budget, orange over it
    return v;
  }
  if (page === 'stages') {
    v.ring = st.length ? ring(st, reply.sg) : [];
    var done = 0, sum = 0;
    for (var i = 0; i < st.length; i++) {
      if (st[i] === 2) done++;
      sum += reply.sg && reply.sg[i] ? reply.sg[i][0] : st[i] === 2 ? 100 : 0;
    }
    v.b = st.length ? Math.round(sum / st.length) + '%' : '—';
    v.c = st.length ? done + '/' + st.length + ' етапів' : 'етапів ще немає';
    return v;
  }
  if (page === 'money') {
    var fc = reply.fc || 0;
    v.a = 'сплачено'; v.b = money(reply.paid || 0); v.c = typeof reply.usd === 'number' ? 'грн · $ ' + group(reply.usd) : 'грн';
    v.d = 'прогноз ' + money(fc);
    v.bar = fc > 0 ? [(reply.paid || 0) / fc, (reply.com || 0) / fc, (reply.exp || 0) / fc] : [0, 0, 0];
    v.e = reply.m2 ? 'м² ' + group(reply.m2[0]) + ' → ' + group(reply.m2[1]) : '';
    return v;
  }
  if (page === 'time') {
    var tm = reply.tm;
    if (!tm) { v.b = '—'; v.c = 'дат ще немає'; return v; }
    v.a = ym(tm.f) + ' → ' + ym(tm.t); v.b = days(tm.n);
    v.share = tm.n > 0 ? Math.min(1, tm.e / tm.n) : 0;
    var rows = [];
    if (tm.cur || tm.nx) {
      if (tm.cur) rows.push(['зараз · ' + tm.cur[0], 'ще ' + days(parseInt(tm.cur[1], 10))]);
      if (tm.nx) rows.push(['далі · ' + tm.nx[0], 'з ' + tm.nx[1]]);
    } else if (tm.lg && tm.lg.length) {
      v.c = 'найдовші';
      for (var g = 0; g < tm.lg.length && g < 2; g++) rows.push([tm.lg[g][0], days(tm.lg[g][1])]);
    }
    for (var r = 0; r < rows.length && r < 3; r++) v.rows[r] = rows[r];
    return v;
  }
  var next = reply.next || [];
  if (!next.length) { v.b = 'нічого'; v.c = 'не чекає'; return v; }
  v.a = next[0].d + ' · ' + next[0].t; v.b = (next[0].a ? '≈ ' : '') + group(next[0].k); v.c = 'грн';
  for (var k = 1; k < next.length && k < 4; k++) v.rows[k - 1] = [next[k].d + ' · ' + next[k].t, (next[k].a ? '≈ ' : '') + group(next[k].k) + ' грн'];
  return v;
}

function pad2(n) {
  return (n < 10 ? '0' : '') + n;
}

// «Квартира · 13:40» (another day: «Квартира · 18.12 23:04»), then the link problem if any.
export function footer(fetchedAt, now, problem, object) {
  var parts = [];
  if (object) parts.push(object);
  if (typeof fetchedAt === 'number') {
    var t = new Date(fetchedAt);
    var sameDay = t.getFullYear() === now.getFullYear() && t.getMonth() === now.getMonth() && t.getDate() === now.getDate();
    parts.push((sameDay ? '' : pad2(t.getDate()) + '.' + pad2(t.getMonth() + 1) + ' ') + pad2(t.getHours()) + ':' + pad2(t.getMinutes()));
  }
  if (problem) parts.push(problem);
  return { text: parts.join(' · '), warn: !!problem };
}
