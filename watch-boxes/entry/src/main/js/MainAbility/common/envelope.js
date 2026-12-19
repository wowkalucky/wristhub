// Message envelope shared by watch micro-apps and the WristHub phone app.
// Wire format: JSON string {v, app, id, type, payload}. A reply has type `<type>.res` and the same id.
// ES2015 subset only.

export var PROTOCOL = 1;

export function makeRequest(app, type, payload, id) {
  return JSON.stringify({ v: PROTOCOL, app: app, id: String(id), type: type, payload: payload || {} });
}

export function parseMessage(text) {
  if (typeof text !== 'string' || text === '') return null;
  var m;
  try {
    m = JSON.parse(text);
  } catch (e) {
    return null;
  }
  if (!m || typeof m !== 'object') return null;
  if (m.v !== PROTOCOL || typeof m.id !== 'string' || typeof m.type !== 'string') return null;
  return {
    v: m.v,
    app: typeof m.app === 'string' ? m.app : '',
    id: m.id,
    type: m.type,
    payload: m.payload && typeof m.payload === 'object' ? m.payload : {},
  };
}

export function isReplyTo(msg, id, type) {
  return !!msg && msg.id === id && msg.type === type + '.res';
}
