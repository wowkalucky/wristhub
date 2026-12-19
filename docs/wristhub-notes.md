# WristHub — operational notes

## Identities
- Hub (Android): package `ua.wristhub`, AGC app id `120206005`, signing `signing/wristhub.jks`.
  SHA-256 (watch-side `PEER_FINGERPRINT`): `C994E44137D3BBA579BA75F529DE662FA22B80D06358ED85F9467B34B4439559`.
- Svitlo (watch): bundle `ua.wristhub.svitlo`, debug cert `signing/svitlo-debug.cer`, profile `signing/wristhub-svitlo-debugDebug.p7b`.
  Hub-side fingerprint: `ua.wristhub.svitlo_<base64 of the 65-byte EC public key of the leaf cert>` =
  `ua.wristhub.svitlo_BK2enD4kqdDburQOEFvfqEUk1zM53BW8lA8NlziLOHPJZUXwL+Ap232YgR6rCFDlK06uy31tW3C5WbJDU490tbY=`
  (`openssl x509 -in leaf.pem -noout -pubkey | openssl pkey -pubin -outform DER | tail -c 65 | base64`).
- Boxes (watch): bundle `ua.wristhub.boxes`, project `watch-boxes/`, the same debug cert as Svitlo (so the same public key in the hub-side fingerprint);
  profile — its own `.p7b` from AGC. Hub module `boxes`, message `boxes.state`.

## Build
- Watch: `cd watch && DEVECO_SDK_HOME=/Applications/DevEco-Studio.app/Contents/sdk /Applications/DevEco-Studio.app/Contents/tools/node/bin/node /Applications/DevEco-Studio.app/Contents/tools/hvigor/bin/hvigorw.js --mode module -p product=default clean assembleHap --no-daemon`
- Hub: `cd hub && JAVA_HOME=$(/usr/libexec/java_home -v 17) ./gradlew :core:test :app:assembleDebug`

## Install
- Hub: `adb install -r hub/app/build/outputs/apk/debug/app-debug.apk`. OnePlus blocks it until on the phone: ⋮ → Start deep scan → «continue installation» → tick «I am aware of the risks» → Install anyway → owner's lock pattern. (The green «Install» on that screen is an ad for another app.)
- Watch JS: NO RegExp (lite engine lacks it → install error 34).
- Watch has no Bluetooth JS module (probed 2026-12-10: system.bluetooth, ohos.bluetooth[.ble|Manager|.access] all undefined; system.fetch/file/wearengine/sensor present) — no BLE side channel; Wear Engine is the only data path.
- Watch pages: never name a method `render` or `styleSheet` (the loader overwrites them → TypeError, blank page).
- Watch: push HAP to `/sdcard/haps/`, DevEco Assistant → Apps → Install. Success = logcat `DevecoAssistant ... progress100` + `AppManagerReceiver errorCode :0`. The result dialog text is invisible (white on white) — read it with `uiautomator dump`. Watch JS logs appear in phone logcat tag `jslog` while Assistant → Logs is started.

## Wear Engine status
- 2026-12-09: permission application submitted (Basic device information).
- 2026-12-10: before approval — `requestPermission` and `bondedDevices` both fail with `Scope unauthorized`; Health-side handshake (verifyAppIdentity, API level 13↔14) succeeds.
- 2026-12-16: approved (AGC: Enabled). Auth ok, bonded FIT 4 Pro, `isAppInstalled` true, request → reply 207.
- Message size (phone → watch, app open): 1/2/4 KB delivered (207); 8 KB — no callback at all. Treat 4 KB as the limit (`WearLink.MAX_MESSAGE`). Svitlo reply ≈ 0.5 KB.
- The watch only receives while its app is open: sends with the app closed return 206.
- Bluetooth off → `bondedDevices` lists the watch but `isConnected` false; the hub looks every 2 min and relinks when it is back.
- 2026-12-19: HiWear `getP2pClient(ctx)` returns ONE object per process; `setPeerPkgName/FingerPrint` overwrite it, and
  every registered receiver hears only the peer set last (both receivers got «Бокси»'s messages, Svitlo's never arrived).
  So one watch app per phone process: Svitlo in `HubService`, «Бокси» in `BoxesLinkService` (`android:process=":boxes"`);
  each process keeps its own watch-status prefs file (`watch`, `watch-boxes`).
- After an APK update the service may start in the background and Health refuses it («Health does not has permission to
  start»); the 2-minute check relinks once the watch is connected, opening WristHub does it at once.
- Lite canvas: `arc()` with a negative angle draws nothing; the font has no ✓.
- Watch page JS is 31.7 KB of the 32 KB lite limit (2026-12-16) — any watch-side addition must be tiny.
