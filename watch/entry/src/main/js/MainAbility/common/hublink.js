// Request/reply over the WristHub P2P channel. Transport and timers are injected:
//   client = { send(text, onFail(code)), onMessage(cb(text)) }
//   timer  = { set(fn, ms) -> handle, clear(handle) }
// Only the latest request is live: a newer request, a timeout or a send failure
// makes any later reply to an older id be ignored. The same type asked again while
// live is not re-sent: the reply goes to the latest caller. ES2015 subset only.

import { makeRequest, parseMessage, isReplyTo } from './envelope.js';

export function createHubLink(client, timer, timeoutMs) {
  var seq = 0;
  var live = null; // {id, type, onReply, onError, handle}

  function finish() {
    var cur = live;
    live = null;
    if (cur) timer.clear(cur.handle);
    return cur;
  }

  client.onMessage(function (text) {
    var msg = parseMessage(text);
    if (!live || !isReplyTo(msg, live.id, live.type)) return;
    var cur = finish();
    cur.onReply(msg.payload);
  });

  function request(app, type, payload, onReply, onError) {
    if (live && live.type === type) { live.onReply = onReply; live.onError = onError; return; }
    finish();
    seq += 1;
    var id = String(Date.now()) + '-' + seq;
    var req = { id: id, type: type, onReply: onReply, onError: onError, handle: null };
    live = req;
    req.handle = timer.set(function () {
      if (live !== req) return;
      finish();
      req.onError('timeout');
    }, timeoutMs);
    client.send(makeRequest(app, type, payload, id), function () {
      if (live !== req) return;
      finish();
      req.onError('unreachable');
    });
  }

  return { request: request };
}
