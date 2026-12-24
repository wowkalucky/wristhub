// Current power state from a parsed Schedule. ES2015 subset only.

export var STALE_MS = 2 * 60 * 60 * 1000;
var DAY_MIN = 1440;

function pad2(n) {
  return (n < 10 ? '0' : '') + n;
}

export function dateKey(d) {
  return d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate());
}

function findDay(schedule, key) {
  for (var i = 0; i < schedule.days.length; i++) {
    if (schedule.days[i].date === key) return schedule.days[i];
  }
  return null;
}

function unknown(reason, today) {
  return { kind: 'unknown', reason: reason, next: null, today: today };
}

export function computeState(schedule, now, fetchedAt) {
  if (!schedule || schedule.status !== 'ok') return unknown('nodata', null);

  if (schedule.unpublished && !schedule.days.length) {
    if (fetchedAt === null || fetchedAt === undefined || now.getTime() - fetchedAt > STALE_MS) return unknown('stale', null);
    return { kind: 'none', reason: 'unpublished', next: null, today: null };
  }
  var today = findDay(schedule, dateKey(now));
  if (fetchedAt === null || fetchedAt === undefined || now.getTime() - fetchedAt > STALE_MS) {
    return unknown('stale', today);
  }
  if (!today) return unknown('no-today', null);

  var tomorrow = findDay(schedule, dateKey(new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1)));
  var nowMin = now.getHours() * 60 + now.getMinutes();
  var list = today.outages;

  for (var i = 0; i < list.length; i++) {
    var o = list[i];
    if (nowMin >= o.from && nowMin < o.to) {
      var next = { atMin: o.to, dayOffset: 0, toOn: true };
      if (o.to === DAY_MIN && tomorrow && tomorrow.outages.length && tomorrow.outages[0].from === 0) {
        next = { atMin: tomorrow.outages[0].to, dayOffset: 1, toOn: true };
      }
      return { kind: 'off', reason: null, next: next, today: today };
    }
  }

  for (var j = 0; j < list.length; j++) {
    if (list[j].from > nowMin) {
      return { kind: 'on', reason: null, next: { atMin: list[j].from, dayOffset: 0, toOn: false }, today: today };
    }
  }

  var nextTomorrow = tomorrow && tomorrow.outages.length
    ? { atMin: tomorrow.outages[0].from, dayOffset: 1, toOn: false }
    : null;
  return { kind: 'on', reason: list.length ? null : 'empty', next: nextTomorrow, today: today };
}
