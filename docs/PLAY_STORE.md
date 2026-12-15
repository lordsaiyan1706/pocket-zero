# Google Play readiness notes

## Permissions

| Permission | Why | Notes |
|---|---|---|
| Notification listener (`BIND_NOTIFICATION_LISTENER_SERVICE`) | Core feature: read payment notifications | Granted by the user in system Settings after an in-app explanation. Never requested silently. |
| `POST_NOTIFICATIONS` | Only for the user-initiated "test detection" notification | Requested at the moment the user taps *Run test*. |
| `USE_BIOMETRIC` | Optional app lock | |
| `READ_SMS` | Build transaction history from past bank SMS | Optional. Requested only after the in-app disclosure on the Bank SMS screen (Settings, or the Home card). |
| `RECEIVE_SMS` | Record new bank SMS as they arrive | Optional, same disclosure; only acts while "Read new bank SMS" is on. |

`android.hardware.telephony` is declared `required="false"`, so devices without telephony still install the app and
use notification capture.

**SMS on Google Play.** `READ_SMS`/`RECEIVE_SMS` are restricted permissions. Pocket Zero falls under the policy's
"SMS-based money management" exception ("apps that track and manage budget", permitted: `READ_SMS`, `RECEIVE_SMS`,
`RECEIVE_MMS`, `RECEIVE_WAP_PUSH`). Approval is not automatic:

- Submit the **Permissions Declaration Form** in Play Console (use case: SMS-based money management), with a video of the
  disclosure → permission → scan → review flow. Without the form the app can be removed.
- SMS must be core functionality: present SMS history as a primary way the app builds the ledger.
- Keep the prominent disclosure before the permission request (it lists what's read, what's skipped, that nothing
  leaves the phone, and how to stop).
- Spyware policy: budgeting apps "may not exfiltrate or share non-financial or personal SMS history". Pocket Zero reads
  only business senders, keeps only messages that read as transactions, and uploads nothing.
- Re-submit the form if SMS use changes. If Play declines, ship a build without these two permissions; SMS still reach
  Pocket Zero through messaging-app notifications.

Not requested: Call Log, Contacts, Location, Internet for user data, `QUERY_ALL_PACKAGES`, or
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`. For battery, the app opens the system list rather than asking for an exemption.

## Policy points

- **Prominent disclosure:** onboarding explains what is read, from which apps, where it is stored, and the limits
  (only what apps notify; no bank access), before sending the user to Settings. The Bank SMS screen does the same for
  SMS before asking for SMS permissions.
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
      The privacy policy must mention SMS: read on the device to record transactions, never transmitted.
- [ ] Submit the SMS Permissions Declaration Form (see above) and wait for approval before rolling out.
- [ ] Test on Android 8, 11, 13 and 15, including OEM builds with aggressive battery management.
- [ ] Verify notification formats on real devices for each enabled source and add rules for any misses.
