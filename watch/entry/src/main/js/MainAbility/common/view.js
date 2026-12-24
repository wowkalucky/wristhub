// Screen model: everything the main page draws, computed from the cache and the clock.
// Matches the approved design (canvas «Світло — екрани»). ES2015 subset only.

import { computeState, dateKey, STALE_MS } from './state.js';
import { minToRad, hhmm, statusLine, updatedLine } from './ring.js';

export var COLORS = {
  outage: '#FF7A1A',
  past: '#7A4A2A',
  grey: '#3A4048',
  track: '#1E2A22',
  trackDim: '#22262B',
  free: '#4CC38A', // whole ring when the day has no outages at all
  on: '#FFC940',
  off: '#FF9A52',
  neutral: '#C9D1DA',
  muted: '#9AA4AF',
  warn: '#FF9A52',
};

function trackFor(day) {
  return day && !day.outages.length && !(day.maybe && day.maybe.length) ? COLORS.free : COLORS.track;
}

var LINK_ERRORS = { timeout: 1, unreachable: 1, network: 1 };

function pad2(n) {
  return (n < 10 ? '0' : '') + n;
}

function findDay(schedule, key) {
  if (!schedule || !schedule.days) return null;
  for (var i = 0; i < schedule.days.length; i++) {
    if (schedule.days[i].date === key) return schedule.days[i];
  }
  return null;
}

function base(bulb, stateText, stateColor, line1, line2, track) {
  return {
    bulb: bulb, stateText: stateText, stateColor: stateColor,
    line1: line1, line2: line2, line2Color: COLORS.muted,
    arcs: [], now: null, track: track,
  };
}

function arc(from, to, color) {
  return { start: minToRad(from), end: minToRad(to), color: color };
}

function queueOf(cache) {
  return (cache.settings && cache.settings.queue) || (cache.schedule && cache.schedule.queue) || '';
}

export function buildView(cache, now, dayOffset, lastError) {
  var hasData = !!(cache.schedule && cache.schedule.status === 'ok');

  if (!hasData && lastError && LINK_ERRORS[lastError]) {
    return base('unknown', 'немає зв’язку', COLORS.neutral, 'Відкрий WristHub на телефоні', 'і перевір Bluetooth', COLORS.trackDim);
  }
  if (lastError === 'no-settings' || (!cache.settings && !hasData && lastError !== 'loading')) {
    return base('unknown', 'немає налаштувань', COLORS.neutral, 'Налаштуй у WristHub', 'на телефоні: черга або рахунок', COLORS.trackDim);
  }
  if (!hasData && lastError === 'loading') {
    return base('unknown', 'оновлюю…', COLORS.neutral, '', '', COLORS.trackDim);
  }

  var queue = queueOf(cache);

  if (dayOffset === 1) {
    var t = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1);
    var day = findDay(cache.schedule, dateKey(t));
    var v1 = base('none', 'завтра', COLORS.neutral, 'Черга ' + queue + ' · завтра ' + pad2(t.getDate()) + '.' + pad2(t.getMonth() + 1), '', COLORS.track);
    var stale = !cache.fetchedAt || now.getTime() - cache.fetchedAt > STALE_MS;
    if (stale) {
      // An old "no outages" for tomorrow may simply predate the published schedule.
      v1.line2 = updatedLine(cache.fetchedAt, now) + ' · дані застарілі';
      v1.line2Color = COLORS.warn;
      v1.track = COLORS.trackDim;
      if (day) v1.arcs = day.outages.map(function (o) { return arc(o.from, o.to, COLORS.grey); });
      return v1;
    }
    if (!day) {
      v1.line2 = cache.schedule.unpublished ? 'графіків не публікують' : 'розкладу ще немає';
      return v1;
    }
    v1.track = trackFor(day);
    v1.arcs = day.outages.map(function (o) { return arc(o.from, o.to, COLORS.outage); });
    v1.line2 = day.outages.length
      ? 'перше: ' + hhmm(day.outages[0].from) + '–' + hhmm(day.outages[0].to)
      : 'відключень не заплановано';
    return v1;
  }

  var state = computeState(cache.schedule, now, cache.fetchedAt);
  var nowMin = now.getHours() * 60 + now.getMinutes();
  var line2 = updatedLine(cache.fetchedAt, now);
  var v;

  if (state.kind === 'none') {
    return base('none', 'без відключень', COLORS.on, statusLine(queue, state), line2, COLORS.free);
  }
  if (state.kind === 'unknown') {
    v = base('unknown', 'стан невідомий', COLORS.neutral, statusLine(queue, state), line2, COLORS.trackDim);
    if (state.today) {
      v.arcs = state.today.outages.map(function (o) { return arc(o.from, o.to, COLORS.grey); });
    }
  } else {
    v = state.kind === 'on'
      ? base('on', 'світло є', COLORS.on, statusLine(queue, state), line2, COLORS.track)
      : base('off', 'немає світла', COLORS.off, statusLine(queue, state), line2, COLORS.track);
    v.track = trackFor(state.today);
    state.today.outages.forEach(function (o) {
      if (o.to <= nowMin) v.arcs.push(arc(o.from, o.to, COLORS.past));
      else if (o.from < nowMin) {
        v.arcs.push(arc(o.from, nowMin, COLORS.past));
        v.arcs.push(arc(nowMin, o.to, COLORS.outage));
      } else v.arcs.push(arc(o.from, o.to, COLORS.outage));
    });
    v.now = minToRad(nowMin);
  }

  if (lastError && LINK_ERRORS[lastError]) {
    v.line2 = line2 + ' · немає зв’язку';
    v.line2Color = COLORS.warn;
  }
  return v;
}
