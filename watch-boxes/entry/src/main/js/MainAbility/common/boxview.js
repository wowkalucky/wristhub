// «Бокси» ring from the hub's boxes.state reply — the same picture as the phone widget. ES2015 subset only.
//   reply = {off: true} | {now: 'YYYY-MM', n, months: [{m, k?, b: ['1'..], x: [not distributed]}]}

export var COLORS = { ok: '#4CC38A', accent: '#FF7A1A', track: '#2A2E35', text: '#F2F4F7', muted: '#9AA4AF' };

var SHORT = ['січ', 'лют', 'бер', 'кві', 'тра', 'чер', 'лип', 'сер', 'вер', 'жов', 'лис', 'гру'];
var GAP = 0.05; // radians between sectors
var TAU = 2 * Math.PI;

// The lite canvas draws nothing for an arc with a negative angle: keep every arc within 0..2π,
// splitting the one that crosses 3 o'clock (angle 0) in two.
function arcs(start, end) {
  var a = start % TAU;
  if (a < 0) a += TAU;
  var e = a + (end - start);
  if (e <= TAU) return [[a, e]];
  return [[a, TAU], [0, e - TAU]];
}

function short(ym) {
  var i = parseInt(String(ym).substring(5, 7), 10) - 1;
  return SHORT[i] || '';
}

function sectors(labels, colorOf) {
  var out = [];
  var sweep = (2 * Math.PI) / labels.length;
  for (var i = 0; i < labels.length; i++) {
    var start = -Math.PI / 2 + i * sweep + GAP / 2;
    var end = start + sweep - GAP;
    out.push({ start: start, end: end, mid: (start + end) / 2, arcs: arcs(start, end), color: colorOf(i), label: labels[i] });
  }
  return out;
}

function view(kind, segments, center, centerColor, sub, count, index) {
  return { kind: kind, segments: segments, center: center, centerColor: centerColor, sub: sub, count: count, index: index, check: false };
}

export function buildBoxes(reply, index) {
  if (!reply) return view('none', [], '…', COLORS.muted, 'немає даних', 0, 0);
  if (reply.off) return view('off', [], 'Lab', COLORS.muted, '«Бокси» вимкнені', 0, 0);
  var months = reply.months || [];
  if (months.length === 0) {
    var blank = [];
    for (var j = 0; j < Math.max(1, reply.n || 0); j++) blank.push('');
    // The watch font has no ✓: the page draws the check on the canvas.
    var done = view('done', sectors(blank, function () { return COLORS.ok; }), '', COLORS.ok, short(reply.now), 0, 0);
    done.check = true;
    return done;
  }
  var i = Math.max(0, Math.min(index || 0, months.length - 1));
  var m = months[i];
  if (typeof m.k !== 'number') return view('wait', [], '?', COLORS.accent, short(m.m), months.length, i);
  var x = m.x || [];
  var segs = sectors(m.b || [], function (k) { return x.indexOf(m.b[k]) >= 0 ? COLORS.accent : COLORS.ok; });
  return view('ring', segs, String(m.k), COLORS.text, short(m.m), months.length, i);
}

// Swipe left → the next (newer) month, right → the previous one; other directions keep the month.
export function nextIndex(index, count, direction) {
  if (direction === 'left') return Math.min(index + 1, Math.max(0, count - 1));
  if (direction === 'right') return Math.max(index - 1, 0);
  return index;
}

function pad2(n) {
  return (n < 10 ? '0' : '') + n;
}

// «оновлено 13:40» (another day: «оновлено 18.12 23:04»), then the link problem if any — like Svitlo's last line.
export function footer(fetchedAt, now, problem) {
  var parts = [];
  if (typeof fetchedAt === 'number') {
    var t = new Date(fetchedAt);
    var sameDay = t.getFullYear() === now.getFullYear() && t.getMonth() === now.getMonth() && t.getDate() === now.getDate();
    parts.push('оновлено ' + (sameDay ? '' : pad2(t.getDate()) + '.' + pad2(t.getMonth() + 1) + ' ') + pad2(t.getHours()) + ':' + pad2(t.getMinutes()));
  }
  if (problem) parts.push(problem);
  return { text: parts.join(' · '), warn: !!problem };
}
