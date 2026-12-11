# Google Play readiness notes

## Permissions

| Permission | Why | Notes |
|---|---|---|
| Notification listener (`BIND_NOTIFICATION_LISTENER_SERVICE`) | Core feature: read payment notifications | Granted by the user in system Settings after an in-app explanation. Never requested silently. |
| `POST_NOTIFICATIONS` | Only for the user-initiated "test detection" notification | Requested at the moment the user taps *Run test*. |
| `USE_BIOMETRIC` | Optional app lock | |

Not requested: SMS, Call Log, Contacts, Location, Internet for user data, `QUERY_ALL_PACKAGES`, or
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`. For battery, the app opens the system list rather than asking for an exemption.

## Policy points

- **Prominent disclosure:** onboarding explains what is read, from which apps, where it is stored, and the limits
  (only what apps notify; no bank access), before sending the user to Settings.
- **Financial data:** stored locally only. Nothing is transmitted, there is no account, and there are no analytics or
  ads SDKs. The Data safety form should state *no data collected or shared*.
- **Data deletion:** Settings → Delete all local data. Uninstalling also removes everything. Android backup is disabled
  (`allowBackup=false`, data extraction rules exclude all domains).
- **Logging:** production logs carry only processing statuses. R8 strips `Log.v/d/i` from release builds.
  Notification text and amounts are never logged.
- **Claims:** store copy must not promise complete coverage. Capture depends on apps posting notifications.

## Release checklist

- [ ] Configure signing for `release` and build an AAB.
- [ ] Fill in the Data safety form as above, and add the privacy policy (text in Settings → Privacy) to a public URL.
- [ ] Test on Android 8, 11, 13 and 15, including OEM builds with aggressive battery management.
- [ ] Verify notification formats on real devices for each enabled source and add rules for any misses.
