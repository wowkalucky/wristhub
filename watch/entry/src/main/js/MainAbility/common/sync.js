// Refresh policy and cache (de)serialisation. The data comes from the WristHub phone app;
// the transport is injected as deps.hubRefresh(onReply(res), onError(code)) where
//   res = {settings, code, body, fetchedAt, fromCache, error}
// Settings live on the phone; the watch only caches what the hub reports.
// ES2015 subset only; callback style.

import { handleScheduleResponse } from './api.js';

export var REFRESH_MS = 15 * 60 * 1000;
export var TIMER_MS = 60 * 60 * 1000;
export var CACHE_KEY = 'svitlo.cache';

function emptyCache() {
  return { settings: null, schedule: null, fetchedAt: null };
}

export function needsRefresh(cache, nowMs) {
  return cache.fetchedAt === null || cache.fetchedAt === undefined || nowMs - cache.fetchedAt > REFRESH_MS;
}

export function refresh(cache, deps, onResult) {
  deps.hubRefresh(
    function (res) {
      if (!res || !res.settings) {
        onResult(cache, 'no-settings');
        return;
      }
      if (res.error) {
        onResult(cache, res.error);
        return;
      }
      var r = handleScheduleResponse(res.settings, res.code, res.body);
      if (!r.ok) {
        onResult(cache, r.error);
        return;
      }
      onResult({ settings: r.settings, schedule: r.schedule, fetchedAt: res.fetchedAt }, null);
    },
    function (code) {
      onResult(cache, code);
    }
  );
}

// What the page keeps after a refresh: only a successful reply that is not older than what it has.
// The refresh may have started on the empty pre-load cache, so its error must never replace the loaded one.
export function adopt(current, incoming, err) {
  if (err || !incoming) return current;
  if (current && current.fetchedAt && incoming.fetchedAt < current.fetchedAt) return current;
  return incoming;
}

export function loadCache(raw) {
  if (!raw) return emptyCache();
  var c;
  try {
    c = JSON.parse(raw);
  } catch (e) {
    return emptyCache();
  }
  if (!c || typeof c !== 'object') return emptyCache();
  return {
    settings: c.settings || null,
    schedule: c.schedule || null,
    fetchedAt: typeof c.fetchedAt === 'number' ? c.fetchedAt : null,
  };
}

export function saveCache(cache) {
  return JSON.stringify(cache);
}
