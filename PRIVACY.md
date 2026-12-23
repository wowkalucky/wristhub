# WristHub — Privacy Policy

*Last updated: 2026-12-23*

WristHub is an open-source Android app (with companion apps for a HUAWEI watch) published at
https://github.com/wowkalucky/wristhub. It has no server, no account of its own, no analytics and no ads.

## What the app stores

Everything you enter — outage-schedule settings, metering points, garage boxes, building and vehicle records,
exchange rates — is stored **only on your phone**, in the app's private storage. The developer never receives it.

## Network requests

The app downloads public data only: power-outage schedules from the regional distribution operators, tariffs,
exchange rates (bank.gov.ua, minfin.com.ua), and app updates from GitHub. If you set up the «Бокси» feature, it signs in
to the utility's customer cabinet with the login you entered; that login is stored encrypted on the phone and is sent
only to that cabinet.

## Google Drive backup (optional)

If you switch on «Резервні копії», the app asks Google for access with the single scope
`https://www.googleapis.com/auth/drive.file`. With it the app can see and change **only the files it created** — one
daily backup file in a «WristHub» folder on **your own** Google Drive. It cannot see any other file on your Drive.

- The backup holds your WristHub data and settings; it never holds passwords or the cabinet login.
- Data goes directly from your phone to your Google Drive; it does not pass through any server of the developer.
- The app reads your Google account's email address only to show which account the backups go to.
- Switching backups off stops them; you can delete the folder on Google Drive at any time. You can revoke the app's
  access at https://myaccount.google.com/permissions.

WristHub's use of information received from Google APIs adheres to the
[Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy),
including the Limited Use requirements.

## Contact

Questions: open an issue at https://github.com/wowkalucky/wristhub/issues.

---

**Коротко українською.** WristHub не має сервера, реклами чи аналітики; усі дані лишаються на телефоні. Резервні копії
(за бажанням) кладуться у твій власний Google Диск — застосунок бачить лише створені ним файли в папці «WristHub»,
паролі в копію не потрапляють. Відкликати доступ можна на https://myaccount.google.com/permissions.
