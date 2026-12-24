// Ring geometry and display strings. ES2015 subset only.

var DAY_MIN = 1440;

function pad2(n) {
  return (n < 10 ? '0' : '') + n;
}

// Canvas angle: 00:00 at the top, clockwise.
export function minToRad(min) {
  return (min / DAY_MIN) * 2 * Math.PI - Math.PI / 2;
}

export function outageArcs(day) {
  if (!day) return [];
  var arcs = [];
  for (var i = 0; i < day.outages.length; i++) {
    arcs.push({ start: minToRad(day.outages[i].from), end: minToRad(day.outages[i].to) });
  }
  return arcs;
}

export function hhmm(min) {
  return pad2(Math.floor(min / 60)) + ':' + pad2(min % 60);
}

export function statusLine(queue, state) {
  if (state && state.reason === 'unpublished') return 'Графіків відключень не публікують';
  if (state.reason === 'nodata' || state.reason === 'no-today') return 'немає даних';
  if (state.reason === 'empty') return 'відключень не заплановано';
  var line = 'Черга ' + queue;
  if (state.next) {
    line += (state.next.toOn ? ' · увімкнуть: ' : ' · наступне: ') + (state.next.dayOffset === 1 ? 'завтра ' : '') + hhmm(state.next.atMin % DAY_MIN); // 24:00 reads as 00:00
  }
  return line;
}

export function updatedLine(fetchedAt, now) {
  if (fetchedAt === null || fetchedAt === undefined) return 'немає даних';
  var t = new Date(fetchedAt);
  var time = pad2(t.getHours()) + ':' + pad2(t.getMinutes());
  var sameDay = t.getFullYear() === now.getFullYear() && t.getMonth() === now.getMonth() && t.getDate() === now.getDate();
  return 'оновлено ' + (sameDay ? '' : pad2(t.getDate()) + '.' + pad2(t.getMonth() + 1) + ' ') + time;
}
