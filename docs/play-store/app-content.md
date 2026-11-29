# App content declarations (draft answers)

## Content rating (IARC questionnaire)

Category: **"All other app types"** (a utility/collection app, not a game, news or social app).

| Question area | Answer |
|---|---|
| Violence, blood, sexual content, nudity, language, crude humour | No |
| Controlled substances (drugs, alcohol, tobacco) | No |
| Gambling, simulated gambling | No. (Card prices are shown, but nothing is bought, sold, wagered or randomised in the app.) |
| Users can interact or exchange content with other users | No. (The share button hands a picture or PDF to Android's share menu; the app itself has no users, chat or uploads.) |
| Shares the user's location | No |
| Digital purchases | No (no in-app purchases; revisit if the voluntary tip option is added) |
| Unrestricted internet access (a browser) | No |

Expected rating: **Everyone / PEGI 3 / USK 0**.

## Target audience and content

- **Target age groups:** 13–15, 16–17, 18 and over. Leave out the under-13 groups: selecting them puts the app
  under the Families policy, which needs every SDK to be Families-certified and limits what ML Kit may send.
- **Could the app unintentionally appeal to children?** Answer honestly: trading cards are popular with children.
  The listing and graphics should look like a collector's tool (no cartoon art, no creature names), which they do.
  If Play asks, explain that the app is a collection/price tool for collectors and doesn't target children.
- **Ads:** No ads.
- **News app:** No. **Government app:** No. **Health:** No. **Financial features:** No (prices are shown, nothing
  is bought or sold). **COVID-19:** No.
- **Data deletion (account deletion):** not applicable, no accounts.

## Permissions

| Permission | Why the app needs it (for the review and the store page) |
|---|---|
| `CAMERA` | Reading cards when scanning, and recording the short videos a pre-grade is measured from. Asked when first used. |
| `POST_NOTIFICATIONS` (Android 13+) | One notification when a detailed pre-grade finishes analysing in the background, and the progress notification while it runs. Asked once, when the detailed check is first switched on. |
| `INTERNET` | Card data, prices and card pictures from TCGdex. |
| `VIBRATE` | A short vibration when a card is recognised and while tilting during a pre-grade (can be turned off in Settings). |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `FOREGROUND_SERVICE_MEDIA_PROCESSING` | See below. |
| `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK` | Added by WorkManager (Android's background-job library): waiting for a connection before price refreshes and card lookups, and resuming them after a restart. |

No storage permission: backups and photos go through Android's file and photo pickers. Checked in the merged
manifest on 29 Nov 2026: no advertising ID permission, no other permissions added by libraries.

## Foreground service declaration

Play asks for every foreground service type: what it does, why it can't wait, and a short video of it in use
(an unlisted YouTube link is fine).

**What runs:** after a detailed pre-grade, the close-up videos of each corner (8 short 4K videos) are analysed in the
background, which takes one to two minutes. The user sees an ongoing "Analysing close-ups (3 of 8)" notification and
can leave the app; when it's done they get a "ready" notification. Stopping it would lose the recording, which the
user can't redo without the card in hand.

**Declared types:**

- `mediaProcessing` (Android 15+): exactly this use: processing media files the user recorded.
- `dataSync` (Android 14 and older, where `mediaProcessing` doesn't exist).

> **Risk to fix before submitting:** `dataSync` is meant for transferring data (uploads, downloads, syncing), and
> this work doesn't transfer anything. Play reviewers may reject it for that. The safer change: drop `dataSync`,
> keep `mediaProcessing` on Android 15+, and on Android 14 and older run the analysis as ordinary WorkManager
> background work (Android may pause it if the app stays in the background, but WorkManager resumes it and the
> result still arrives). This is an engineering task, listed in PENDING.md.

**Video for the declaration:** record the phone screen during a detailed check: the close-ups, then "Done",
leaving the app, the ongoing notification, and the "ready" notification.

## Other declarations

- **App access:** all features work without signing in; no special access needed for reviewers. Mention that
  scanning and pre-grades need a real card in front of the camera.
- **Advertising ID:** the app doesn't use it. Declare "No". (`com.google.android.gms.permission.AD_ID` isn't in
  the merged manifest; check again before each release in case a new library adds it.)
