// Response handling for be-svitlo.oe.if.ua answers relayed by the WristHub phone app.
// Requests are built on the phone (hub SvitloModule). Pure. ES2015 subset only.

import { parseSchedule } from './schedule.js';

function fail(error) {
  return { ok: false, error: error };
}

export function handleScheduleResponse(settings, code, body) {
  if (settings.mode === 'account' && (code === 204 || code === 404)) return fail('not-found');
  if (code < 200 || code >= 300) return fail('http');

  var json;
  try {
    json = JSON.parse(body);
  } catch (e) {
    return fail('parse');
  }

  var next = settings;
  if (settings.mode === 'account') {
    var cur = json && json.current;
    if (!cur || cur.hasQueue !== 'yes' || !cur.queue || !cur.subQueue) return fail('not-found');
    next = { mode: 'account', account: settings.account, queue: cur.queue + '.' + cur.subQueue };
  }
  var schedule = parseSchedule(json, next.queue);
  // Malformed or changed API: keep the old cache, like any other error.
  if (schedule.status !== 'ok') return fail('nodata');
  return { ok: true, settings: next, schedule: schedule };
}
