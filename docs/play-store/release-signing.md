# Release signing and the first upload

Every app on Google Play is signed. With **Play App Signing** (the default for new apps) there are two keys:

- the **app signing key**, which Google creates and keeps; phones check this one;
- your **upload key**, which you keep and sign each upload with. If it's ever lost or leaked, Google can reset it
  for you (Play Console → Setup → App signing → request upload key reset), so a lost upload key isn't the end of the
  app. Still: keep it safe.

The upload key never goes in this repository. Its file lives in your user folder, and its passwords in your own
Gradle settings, which the build reads.

## 1. Create the upload key (once)

`keytool` comes with the JDK that builds the app. In PowerShell:

```powershell
New-Item -ItemType Directory -Force "$env:USERPROFILE\keys"
```

```powershell
keytool -genkeypair -v -keystore "$env:USERPROFILE\keys\slabless-upload.jks" -alias upload -keyalg RSA -keysize 4096 -validity 10000
```

It asks for a password (twice), your name and a few optional details; the name can be your own or "Slabless". Use a
long password and store it in your password manager.

## 2. Tell Gradle where the key is (once)

Add these four lines to `%USERPROFILE%\.gradle\gradle.properties` (create the file if it doesn't exist). This file
is outside the repository, so the passwords never get committed:

```
slablessUploadStoreFile=C:/Users/<you>/keys/slabless-upload.jks
slablessUploadStorePassword=<the password>
slablessUploadKeyAlias=upload
slablessUploadKeyPassword=<the password>
```

Use forward slashes in the path. With the four set, release builds are signed with the upload key; without them
they come out unsigned (`app/build.gradle.kts`, `signingConfigs`).

## 3. Back it up

Copy `slabless-upload.jks` somewhere safe that isn't this PC (a USB stick, or your password manager's file storage),
together with its password. Without it you'd have to ask Google for an upload key reset, which takes a few days.

## 4. Try the release build on your phone first

Release builds are shrunk and obfuscated (R8, rules in `app/proguard-rules.pro`); a missing rule only shows up when
the app runs. Install a release build signed with the test key over your test build (same key, so it updates in
place and keeps your collection):

```powershell
.\gradlew installRelease -PdebugSignedRelease
```

Then check: scanning a card (card data and prices load), the collection and a card page, a pre-grade (quick and
detailed, the result page, sharing), a photo check, export and restore of a backup, and switching themes. After that,
install the test build again with `.\gradlew installDebug` if you want the debug tools back.

## 5. Build the bundle for Play

```powershell
.\gradlew bundleRelease
```

The file is `app/build/outputs/bundle/release/app-release.aab` (about 67 MB: it holds the native code for every
phone type; each phone downloads only its own part). Upload it in Play Console → Test and release → (a testing track).
The first upload is where Play App Signing is set up: keep "Let Google manage and protect your app signing key".

## Before each new upload

Raise `versionCode` (and usually `versionName`) in `app/build.gradle.kts`: Play refuses an upload whose `versionCode`
it has already seen.

Then add the version to `RELEASES` in `ui/updates/WhatsNew.kt` (a test fails until you do): the app shows it as
"What's new" after the update. Put the same list in Play Console's release notes, which is what the app's "Update
available" banner leads to.
