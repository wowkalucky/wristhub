// «Бокси» ring from the hub's boxes.state reply — the same picture as the phone widget. ES2015 subset only.
//   reply = {off: true} | {now: 'YYYY-MM', n, months: [{m, k?, b: ['1'..], x: [not distributed]}]}

export var COLORS = { ok: '#4CC38A', accent: '#FF7A1A', track: '#2A2E35', text: '#F2F4F7', muted: '#9AA4AF' };

var SHORT = ['січ', 'лют', 'бер', 'кві', 'тра', 'чер', 'лип', 'сер', 'вер', 'жов', 'лис', 'гру'];
var GAP = 0.05; // radians between sectors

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
    out.push({ start: start, end: end, mid: (start + end) / 2, color: colorOf(i), label: labels[i] });
  }
  return out;
}

function view(kind, segments, center, centerColor, sub, count, index) {
  return { kind: kind, segments: segments, center: center, centerColor: centerColor, sub: sub, count: count, index: index };
}

export function buildBoxes(reply, index) {
  if (!reply) return view('none', [], '…', COLORS.muted, 'немає даних', 0, 0);
  if (reply.off) return view('off', [], 'Lab', COLORS.muted, '«Бокси» вимкнені', 0, 0);
  var months = reply.months || [];
  if (months.length === 0) {
    var blank = [];
    for (var j = 0; j < Math.max(1, reply.n || 0); j++) blank.push('');
    return view('done', sectors(blank, function () { return COLORS.ok; }), '✓', COLORS.ok, short(reply.now), 0, 0);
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
