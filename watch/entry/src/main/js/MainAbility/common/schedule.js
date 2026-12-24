// Parsing of svitlo.oe.if.ua schedule responses into a plain model.
// ES2015 subset only (runs on the watch's JS engine).

var DAY_MIN = 1440;

function pad2(n) {
  return (n < 10 ? '0' : '') + n;
}

// No RegExp: the watch's lite JS engine lacks it (install fails with error 34).
function digits(s, from, to) {
  if (to <= from) return -1;
  var n = 0;
  for (var i = from; i < to; i++) {
    var c = s.charCodeAt(i) - 48;
    if (c < 0 || c > 9) return -1;
    n = n * 10 + c;
  }
  return n;
}

export function parseTime(s) {
  if (typeof s !== 'string') return null;
  var colon = s.indexOf(':');
  if (colon < 1 || colon > 2 || s.length !== colon + 3) return null;
  var h = digits(s, 0, colon);
  var min = digits(s, colon + 1, s.length);
  if (h < 0 || min < 0 || min > 59) return null;
  if (h === 24 && min === 0) return DAY_MIN;
  if (h > 23) return null;
  return h * 60 + min;
}

// "02.12.2026" -> "2026-12-02"
function parseDate(s) {
  if (typeof s !== 'string') return null;
  if (s.length !== 10 || s.charAt(2) !== '.' || s.charAt(5) !== '.') return null;
  if (digits(s, 0, 2) < 0 || digits(s, 3, 5) < 0 || digits(s, 6, 10) < 0) return null;
  return s.substring(6, 10) + '-' + s.substring(3, 5) + '-' + s.substring(0, 2);
}

function nextDate(iso) {
  var p = iso.split('-');
  var d = new Date(parseInt(p[0], 10), parseInt(p[1], 10) - 1, parseInt(p[2], 10) + 1);
  return d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate());
}

function normalize(outages) {
  outages.sort(function (a, b) { return a.from - b.from; });
  var out = [];
  for (var i = 0; i < outages.length; i++) {
    var o = outages[i];
    var last = out[out.length - 1];
    if (last && o.from <= last.to) {
      if (o.to > last.to) last.to = o.to;
    } else {
      out.push({ from: o.from, to: o.to });
    }
  }
  return out;
}

function nodata(queue) {
  return { status: 'nodata', queue: queue, updatedAt: null, days: [] };
}

export function parseSchedule(json, queue) {
  var list = json && !Array.isArray(json) ? json.schedule : json;
  if (!Array.isArray(list)) return nodata(queue);
  // The operator answered and published nothing: no outage schedule is in force.
  if (list.length === 0) return { status: 'ok', queue: queue, updatedAt: null, days: [], unpublished: true };

  var byDate = {};
  var order = [];
  var updatedAt = null;

  function bucket(date) {
    if (!byDate[date]) {
      byDate[date] = [];
      order.push(date);
    }
    return byDate[date];
  }

  for (var i = 0; i < list.length; i++) {
    var entry = list[i];
    var date = parseDate(entry && entry.eventDate);
    if (!date || !entry.queues) return nodata(queue);
    var slots = entry.queues[queue];
    if (!Array.isArray(slots)) continue;
    if (entry.createdAt) updatedAt = entry.createdAt;
    var target = bucket(date);
    for (var j = 0; j < slots.length; j++) {
      var from = parseTime(slots[j].from);
      var to = parseTime(slots[j].to);
      if (from === null || to === null || from === DAY_MIN) return nodata(queue);
      if (to > from) {
        target.push({ from: from, to: to });
      } else {
        // crosses midnight (to <= from, e.g. 22:00-02:00 or 22:00-00:00)
        target.push({ from: from, to: DAY_MIN });
        if (to > 0) bucket(nextDate(date)).push({ from: 0, to: to });
      }
    }
  }

  if (order.length === 0) return nodata(queue);
  order.sort();
  var days = [];
  for (var k = 0; k < order.length; k++) {
    days.push({ date: order[k], outages: normalize(byDate[order[k]]) });
  }
  return { status: 'ok', queue: queue, updatedAt: updatedAt, days: days };
}
