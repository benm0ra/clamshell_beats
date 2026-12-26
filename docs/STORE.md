# Publishing on Google Play

What's ready in the repo, and the steps only the owner can do in Play Console.
Play's rules change: check the linked help pages before each step.

## Ready in the repo

| What | Where |
|---|---|
| The Play build (Android App Bundle) | `./gradlew :app:bundlePlay` → `app/build/outputs/bundle/play/app-play.aab`. Same as the release build, minus the self-updater: Play doesn't allow apps to update themselves outside Play, so the `play` build type drops `REQUEST_INSTALL_PACKAGES` and the installer receiver (`app/src/play/AndroidManifest.xml`), and SET → SYSTEM hides UPDATES. |
| Signed bundle on each release | The Release workflow builds `ClamshellBeats-<version>-play.aab` when the private key is in the repo secrets (`THORBOX_KEYSTORE_B64` and the passwords). Without it, no bundle is built. |
| Target API | Android 16 (API 36), which Play requires for new apps and updates since August 31, 2026. |
| 16 KB memory pages | Every native library is built for 16 KB pages, Oboe's included (from 1.9.3). CI and the Release workflow check each one in the APK and the bundle (`tools/check-16kb.sh`) and stop if one isn't. |
| Size | CI prints the bundle's size. Play allows 500 MB for the base module (compressed). |
| Store listing | `fastlane/metadata/android/en-US/`: title, short and full description, icon (512 × 512), feature graphic (1024 × 500), 8 screenshots (1280 × 720, from CI's screenshots: `tools/build-manual.py --shots`), release notes. Paste them in, or upload them with fastlane `supply`. |
| Privacy policy | `docs/PRIVACY.md`. Play needs a public URL: https://github.com/benm0ra/clamshell_beats/blob/main/docs/PRIVACY.md works. |

## The owner's steps

1. **Developer account.** Create one at play.google.com/console (one-time fee, identity check).
   A *personal* account made after November 13, 2023 has to run a **closed test with at least 12 testers,
   opted in for 14 days in a row**, before it can apply for production. An *organization* account
   (needs a D-U-N-S number) doesn't.
   https://support.google.com/googleplay/android-developer/answer/14151465
2. **The signing key.** Use Play App Signing. The key in the repo secrets becomes the **upload key**, and Google
   holds the app signing key. Keep a backup of the upload key; Play can reset it if it's lost.
   - Play-installed copies will then be signed by Google's key. They **won't update over** GitHub builds, or the
     reverse: uninstall one before installing the other. Projects live in the app's storage and go with it, so press PROJECTS → NEW → Back up everything first and import the file afterwards.
3. **Create the app.** Name *Clamshell Beats*, default language English, App, Free.
   The package name is `com.clamshellbeats.app`. It can never change after the first upload.
4. **Store listing.** Paste the text and upload the images from `fastlane/metadata/android/en-US/`.
   Category: *Music & Audio*. Contact: an email address (required) and the GitHub URL.
5. **App content** (Policy → App content):
   - **Privacy policy:** the URL above.
   - **Ads:** No ads.
   - **App access:** All functionality is available without special access.
   - **Content rating:** fill in the questionnaire. A music tool with no user-to-user chat, no purchases and no
     gambling normally rates *Everyone* / *PEGI 3*.
   - **Target audience:** 13+ (or 18+). Not for children, which avoids the Families policy.
   - **Data safety:** the app doesn't collect or share user data (see the privacy policy). Suggested answers:
     *Does your app collect or share any of the required user data types?* **No.** Everything stays on the
     device. Local-network Link and Wi-Fi MIDI traffic, and Android share-sheet actions, are user-initiated
     transfers, which Play's guidance treats as neither collection nor sharing. Check this against the form's
     current help text.
   - **Microphone:** RECORD_AUDIO is a runtime permission used in the foreground. Play doesn't need a special
     declaration for it, but the listing should say what it's for (the description does).
   - **Government / financial / health / news / COVID apps:** not applicable.
6. **Closed testing.** Upload `ClamshellBeats-<version>-play.aab` to a closed testing track and add the testers'
   email addresses (or a Google Group). Share the opt-in link. After 14 days with 12 or more opted in, apply for
   production access from the Dashboard.
7. **Production.** Promote the release. Review usually takes a few days.

## Things to know

- **Devices.** The bundle only has arm64 native code, which covers current phones, tablets and the Thor. It won't be
  offered to x86-only Chromebooks or emulators.
- **Trademarks.** The listing mentions the AYN Thor and Ableton Link only to describe compatibility, with a
  notice. Keep other brands out of the title, short description and graphics, and check a new screenshot for preset
  and sample names that belong to someone else.
- **GPL.** The app is GPL-3.0-or-later, which Play allows. The listing links the source code. Keep the GitHub
  source in step with what's published.
- **Updating.** Each Play upload needs a higher versionCode. The build's versionCode is the minutes since
  2026-01-01 at the commit, so a newer commit always has a higher one.
