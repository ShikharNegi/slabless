# Data safety form (draft answers)

How Google defines it: data is **collected** when the app sends it off the phone (to you or to a third party);
data **shared** means transferred to a third party. Data processed only on the phone isn't collected. Check these
answers against the live form: the questions and Google's library disclosures change.

## Overview questions

| Question | Draft answer | Why |
|---|---|---|
| Does your app collect or share any of the required user data types? | **Yes** | ML Kit sends usage metrics to Google; lookups send search text to TCGdex. |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | TCGdex and ML Kit both use HTTPS. |
| Do you provide a way for users to request that their data is deleted? | **No** (or "not applicable") | There's no account and nothing is stored on any server you run. Data on the phone can be deleted in the app or by uninstalling. |

## Data types

### App info and performance → Diagnostics, and Device or other IDs

Source: Google's ML Kit (on-device text recognition, the bundled `text-recognition` library). Google's
["Prepare for Google Play's data disclosure requirements"](https://developers.google.com/ml-kit/android-data-disclosure)
page says the ML Kit SDKs collect device information, app information and performance metrics for diagnostics and
usage analytics, and, for bundled features, a per-installation identifier. It says this is encrypted in transit and
not shared with third parties.

| | Diagnostics | Device or other IDs |
|---|---|---|
| Collected | Yes | Yes |
| Shared | No (Google processes it as ML Kit's provider) | No |
| Processed ephemerally | No | No |
| Required or optional | Required (users can't turn it off in the app) | Required |
| Purposes | Analytics (Google's ML Kit usage analytics); App functionality | Analytics |

Copy the exact answers Google's ML Kit page recommends at submission time; they override this table if they differ.

### App activity → In-app search history (decision for the owner)

What happens: to find a card, the app sends TCGdex the name and number read from it or typed into search; price
refreshes send TCGdex the card ids of cards you own. TCGdex is an independent, public database; the app has no
agreement with it about logging.

Two reasonable ways to answer:

1. **Declare it (cautious, recommended):** In-app search history, collected: yes, shared: yes (with TCGdex),
   required, purpose App functionality, not processed ephemerally (you can't promise how TCGdex handles its logs).
2. **Don't declare it:** only if you decide the card names and numbers aren't data about the user. They're text
   printed on a card, not personal information; but a search history can say something about a person, and
   Google reviews this.

Option 1 costs nothing but a line on the store page ("Data shared: App activity") and avoids a rejection later.

### Not collected (for the form's "no" answers)

Location, personal info (name, email, …), financial info, health, messages, photos and videos (analysed on the
phone; videos deleted after analysis; nothing uploaded), audio, files and docs (backups go only where the user
saves them), calendar, contacts, web browsing.

Photos and videos are a common question: the camera picture, recorded videos and gallery photos are processed on
the phone only, so they are **not collected**. The share button sends a pre-grade image or PDF only where the
user chooses, through Android's share menu; Google treats user-initiated sharing to other apps as not collected
by your app.

## Security practices section

- Data is encrypted in transit: **Yes**.
- Users can request data deletion: **No** (no server-side data; see above).
- Committed to Play Families Policy: not applicable (not a children's app, see app-content.md).
- Independent security review: **No**.
