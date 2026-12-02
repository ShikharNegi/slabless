# Play Store documents (drafts)

Drafts for the Play Console, kept in the repo so they change together with the app. Nothing here is submitted
yet: the owner reviews each one before publishing. Placeholders look like `[YOUR NAME]`.

| File | What it's for | Where it goes in the Play Console |
|---|---|---|
| [privacy-policy.md](privacy-policy.md) | The privacy policy Play requires (the app uses the camera). Needs a public URL. | App content → Privacy policy |
| [store-listing.md](store-listing.md) | App name, short and full description, category, contact | Grow → Store presence → Main store listing |
| [data-safety.md](data-safety.md) | Answers for the Data safety form | App content → Data safety |
| [app-content.md](app-content.md) | Content rating questionnaire, target audience, ads, permissions and foreground-service declarations | App content |
| [graphics/](graphics/) | Icon, feature graphic and eight screenshots, drawn by `StoreGraphicsTest` (see store-listing.md) | Grow → Store presence → Main store listing → Graphics |
| [release-signing.md](release-signing.md) | Creating and keeping the upload key, testing the release build, building the bundle | Test and release; Setup → App signing |

Rules that apply to everything here (same as the app):

- No creature names, logos or artwork, and no claim of being affiliated with any card game publisher.
- The pre-grade is always called an estimate, never an official grade, and the app never says whether a card is
  worth grading.

Hosting the privacy policy: `.github/workflows/pages.yml` builds the page from `privacy-policy.md` with
`scripts/build_privacy_page.py` (which refuses while placeholders are left) and publishes it with GitHub Pages
whenever the policy changes on `main`. It runs only once the repository is public (free Pages needs a public repo) and
Pages is set to "GitHub Actions" (Settings → Pages → Source). The policy is then at
https://shikharnegi.github.io/slabless/privacy/. Any public page works, as long as it stays up.

These drafts aren't legal advice. Facts about third-party libraries (ML Kit) were checked against Google's pages
on 29 Nov 2026; check them again before submitting, as they can change.
