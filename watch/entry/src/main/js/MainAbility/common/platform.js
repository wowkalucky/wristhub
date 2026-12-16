// The only module that touches the device: storage, timers and the Wear Engine P2P channel.
import file from '@system.file';
import wearengine from '@system.wearengine';

var PHONE_PKG = 'ua.wristhub';
var PHONE_FP = 'C994E44137D3BBA579BA75F529DE662FA22B80D06358ED85F9467B34B4439559';
var SEND_FAILURE = 206;

// Minimal P2P over the native wearengine/FeatureAbility calls (what Huawei's wearengine.js
// 5.0.2.300 does for text messages) — the full SDK pushed the page past the 32 KB JS limit.
// client for createHubLink: { send(text, onFail), onMessage(cb), close() }
export function createClient() {
  var listener = null;
  var noop = function () {};
  wearengine.setPackageName({ appName: PHONE_PKG, complete: noop, fail: noop });
  wearengine.setFingerprint({ appName: PHONE_PKG, appCert: PHONE_FP, complete: noop, fail: noop });
  FeatureAbility.subscribeMsg({
    success: function (data) {
      if (data && !data.isRegister && !data.isFileType && listener && typeof data.message === 'string') {
        console.info('wristhub rx ' + data.message.length);
        listener(data.message);
      }
    },
    fail: function () { console.error('wristhub: subscribe failed'); }
  });
  return {
    send: function (text, onFail) {
      FeatureAbility.sendMsg({
        deviceId: 'remote', bundleName: PHONE_PKG, abilityName: '', message: text,
        success: noop,
        fail: function () { onFail(SEND_FAILURE); }
      });
    },
    onMessage: function (cb) { listener = cb; },
    close: function () { FeatureAbility.unsubscribeMsg(); }
  };
}

export var timer = {
  set: function (fn, ms) { return setTimeout(fn, ms); },
  clear: function (h) { clearTimeout(h); }
};

// Cache lives in a file: lite @system.storage values are capped at 128 bytes, far below the schedule cache.
function uri(key) {
  return 'internal://app/' + key + '.json';
}

export function loadRaw(key, cb) {
  file.readText({ uri: uri(key), success: function (d) { cb(d && d.text ? d.text : null); }, fail: function () { cb(null); } });
}

export function saveRaw(key, value) {
  file.writeText({ uri: uri(key), text: value, fail: function (data, code) { console.error('wristhub: cache write failed ' + code); } });
}
