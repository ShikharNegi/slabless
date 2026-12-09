# Store listing (draft)

Character limits are the Play Console's. No creature names, logos or artwork anywhere in the listing, the
screenshots or the feature graphic (the store would also reject unlicensed trademarks).

## App name (max 30)

**Slabless: Card Collection** (25)

Alternatives: "Slabless – Card Tracker" (23), "Slabless: Cards & Pre-grade" (27).

## Short description (max 80)

**Track your trading cards and prices, and estimate their condition from a video.** (78)

## Full description (max 4,000)

> Slabless is a free app for trading card collectors. Scan your cards, see what your collection is worth, and get
> an estimate of a card's condition from a short video, all on your phone, with no account and no ads.
>
> **Scan cards in seconds**
> Point the camera at a card: Slabless reads its number and name and finds it in the TCGdex card database. Keep
> scanning and add a whole stack at once, then set the condition, price paid and binder for all of them.
> No connection? Scans wait and are matched when you're back online.
>
> **Your collection, organised**
> Sort cards into your own coloured binders, track every version and condition you own, and search by name,
> number or set name. Browse as a list or a grid of card pictures. Each card has its own page with its versions and
> your copies.
>
> **Complete your sets**
> See how far along each set is, which cards you have and which are still missing.
>
> **Prices that stay up to date**
> Cardmarket (EUR) prices with TCGplayer (USD) as a second source, refreshed once a day, with a 30- and 90-day
> price chart for each card and a chart of your collection's value over time.
>
> **Trade sheet**
> Pick the cards you have for trade and the cards you're looking for, and share them as one picture, sized for a
> story or a post.
>
> **Pre-grade: an estimate before you submit**
> Record a short video of the card tilting under the phone's torch. Slabless measures centering, looks for
> whitening and marks on the corners and edges, and checks the surface for scratches that catch the light. You get
> an estimated grade range on a 1–10 scale, with sub-grades and what's holding it back, plus zoomable pictures of
> every corner and edge. A guide shows which way to tilt, and a detailed check adds close-ups of each corner.
> No time for a video? Check a photo from your gallery for centering.
>
> It's an estimate from a phone camera, not an official grade: professional grading can differ. Slabless shows
> what it measured and why; you decide what to do with your card.
>
> **Private by design**
> No accounts and no ads. Your collection and pre-grades stay on your phone. Back up to a single file
> (with your pre-grade pictures) whenever you like, or export a spreadsheet.
>
> **Make it yours**
> A calm, readable design with a choice of colour themes, each in light and dark.
>
> Card data and prices come from TCGdex, a free, open card database. Prices are a guide only.
> Slabless is an independent, free app. It is not affiliated with or endorsed by any trading card game publisher.
> Card names and images belong to their owners.

(about 2,500 characters; room to add release highlights later. Paste it as plain text: headings on their own line, no asterisks.)

## Category and tags

- **Category:** Tools. (Alternatives: Lifestyle, Entertainment. Tools fits "scanner + estimate"; pick by where
  similar collection apps sit in your country's store.)
- **Tags** (pick up to 5 from Play's list when it's shown): collecting, scanner, price tracker, organiser.

## Contact details

- **Email (required, public):** slablessapp@gmail.com (the app's own address, shown on the store page).
- **Website (optional):** the GitHub repository, https://github.com/ShikharNegi/slabless (once it's public).
- **Privacy policy URL:** https://shikharnegi.github.io/slabless/privacy/ (published by the "Privacy policy page"
  workflow once the repository is public and Pages is on; see README).

## Graphics needed

Ready in [graphics/](graphics/) (mockup approved Dec 2026). The screens are the real app in the default theme (Classic dark until Dec 2026; regenerate for the blue default) with
a made-up collection: invented card names and plain drawn card pictures, no card artwork.

| Asset | File | Notes |
|---|---|---|
| App icon | `icon-512.png` (512 × 512) | The home-screen icon's layers, full square (Play rounds the corners). |
| Feature graphic | `feature-graphic.png` (1024 × 500) | Icon tile, "Slabless", "Scan. Track. Pre-grade.", "Free · No account · Everything on your phone". |
| Phone screenshots | `screenshot-1` … `screenshot-8` (1080 × 1920, in this order) | 1 "See what your collection is worth" (Home), 2 "Every card, sorted into binders" (Collection grid), 3 "Follow each card's price" (card page chart), 4 "Pre-grade with a short tilt video" (camera), 5 "An estimated grade, with the reasons" (result), 6 "Free. No account. On your phone." (Settings, themes), 7 "See how close each set is" (a set's page), 8 "Share what you trade" (the trade picture). Play shows up to 8. |

To redraw them after the app changes: `./gradlew testDebugUnitTest -Pscreenshots --tests "app.slabless.ui.store.*"`
(`StoreGraphicsTest`), then `python scripts/store_graphics.py`, which copies them here as 24-bit PNGs (Play doesn't
take transparency) and checks the sizes.

## Release notes for the first release (max 500)

> First release: scan cards, organise them in binders, follow their prices, and get an estimated grade from a short
> video (or centering from a photo). Everything stays on your phone.
