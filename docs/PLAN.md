# Fitch — Android downloader app plan

Plan date: 19 Dec 2026
Status: plan agreed, not started. Built milestone by milestone (see section 11).

Fitch is a personal Android app, written in Kotlin, that downloads videos, audio, photos and stories from links. Everything runs on the phone. There is **no server**, no hosting and no monthly cost. It is for one person only (the owner) and is installed from GitHub Releases, not Google Play.

The design is the same as **Tally** (the gmail-budget-tracker app): the same colours, fonts, icons, glass cards and dark mode. The download engine is based on parts of **Seal** (github.com/JunkFood02/Seal, GPL-3.0).

## 1. What the app does

- **Paste a link** or **share a link** from any app (YouTube, Instagram, Facebook, TikTok, X and others) to Fitch.
- Shows the title, thumbnail, length and the qualities you can pick.
- Downloads **video**, **audio only** (mp3, m4a, opus) or **photos**.
- **Instagram:** posts, carousels (many photos or videos in one post), reels, stories, highlights, and profile photos. It works for **private accounts you follow**, once you sign in.
- **Facebook:** videos, reels, photos and albums. Stories are **experimental** (see section 5).
- Saves files to `Download/Fitch/` (and photos also show in the Gallery).
- Downloads list with progress, cancel, retry and history.
- Notifications with progress, plus a "done" notification that opens the file.
- App lock with fingerprint or face, and encrypted login sessions.

## 2. Architecture

| Part | Choice |
| --- | --- |
| Language | Kotlin |
| UI | Jetpack Compose + Material 3, Tally design system |
| Structure | Same as Tally: screens, view models, repository, data sources |
| Local database | Room (download history and queue) |
| Background work | WorkManager + a foreground service while downloading |
| General download engine | **yt-dlp** through `youtubedl-android` (bundled Python) |
| Video and audio joining | **ffmpeg** (youtubedl-android `ffmpeg` module) |
| Photos and stories engine | **gallery-dl**, run on the same bundled Python (to be tested in milestone 2). Fallback: Fitch's own Kotlin Instagram and Facebook readers |
| Network | OkHttp, HTTPS only |
| Images | Coil |
| Secure storage | Android Keystore (AES-256-GCM), the same `SecretBox` as Tally |
| App lock | AndroidX Biometric, the same lock screen as Tally |
| Minimum Android | Android 8.0 (API 26), like Tally |

### Why two engines?

We checked the yt-dlp source code (Dec 2026):

| Content | yt-dlp | gallery-dl |
| --- | --- | --- |
| Instagram reels and video posts | Yes | Yes |
| Instagram photo posts | **No** ("There is no video in this post") | Yes |
| Instagram carousel photos | **No** (only video items) | Yes |
| Instagram stories | Videos only, photo stories are skipped | Yes (photos and videos) |
| Instagram highlights | Partly | Yes |
| Facebook videos and reels | Yes | Yes |
| Facebook photos and albums | **No** | Yes |
| Facebook stories | **No** | **No** |
| YouTube, TikTok, X and 1,000+ other sites | Yes | Some |

So Fitch picks the engine by link:

```
Link → Link checker
        ├── instagram.com / facebook.com photos, stories, highlights → gallery-dl (or Fitch reader)
        ├── facebook.com/stories → Fitch Facebook story reader (experimental)
        └── everything else (YouTube, reels, TikTok, …) → yt-dlp
                         ↓
                    ffmpeg (join / convert)
                         ↓
                Download/Fitch/ + notification + history
```

Both yt-dlp and gallery-dl can be **updated inside the app**, without a new APK. This matters because Instagram, Facebook and YouTube change often.

## 3. Screens (Tally style)

1. **Home:** a big "Paste link" field (it reads the clipboard), the last 5 downloads, and an engine status line ("yt-dlp up to date").
2. **Preview sheet:** thumbnail, title, account name. Choose Video / Audio / Photo, the quality, and for carousels and stories, tick the items you want.
3. **Downloads:** running, waiting, done and failed tabs. Tap an item to open, share or delete the file.
4. **Accounts:** Instagram and Facebook cards: "Signed in as @name", "Sign out", "Session last checked".
5. **Settings:** default quality, audio format, save folder, engine updates (Stable / Nightly), app lock, "Delete all data".

## 4. Parts reused from Tally and Seal

From **Tally** (same owner, copy freely):
- `ui/theme/*` (colours, DM Sans font, Lucide icons, glass), shared components, haptics
- `LockScreen.kt` and the biometric setup
- `SecretBox.kt` (Keystore encryption)
- `Notifier.kt` style notifications
- GitHub Actions: build, release (signed APK), screenshots
- Debug keystore approach and versioning (`VERSION` file)

From **Seal** (GPL-3.0, keep the licence and credit):
- Starting yt-dlp and ffmpeg when the app opens
- Reading video info and the list of formats
- yt-dlp options for quality, audio conversion, file names and thumbnails
- Progress reading and cancel
- Updating yt-dlp inside the app

Fitch keeps Seal's GPL-3.0 `LICENSE` file and this credit line in the README and the About screen: "Download engine based on Seal by JunkFood02 (GPL-3.0)". Seal's name and icon are **not** used.

## 5. Instagram and Facebook login (private accounts)

### How sign-in works

1. In **Accounts**, tap "Sign in to Instagram" (or Facebook).
2. Fitch opens the **official** `https://www.instagram.com/accounts/login/` (or `https://m.facebook.com/login/`) page inside the app.
3. You type your username, password and two-factor code **on Instagram's own page**. Fitch does not read or save your password.
4. After sign-in, Fitch keeps only the **session cookies** (for Instagram: `sessionid`, `csrftoken`, `ds_user_id`; for Facebook: `c_user`, `xs`). They are encrypted with the Android Keystore right away.
5. The in-app browser data is then cleared. The cookies exist only in Fitch's encrypted store.
6. When a download needs them, Fitch decrypts the cookies in memory, writes a temporary cookie file inside the app's private folder for yt-dlp or gallery-dl, and deletes it as soon as the job ends.

### What you can download

- Anything **your own account can already see**: public accounts, and private accounts that you follow.
- Fitch cannot see private accounts you don't follow. Nothing can, and Fitch does not try.

### Account safety (important)

Instagram and Facebook can **restrict or lock accounts** that look automated. To lower that risk:
- Fitch makes one request at a time, with short waits between items.
- No bulk "download whole profile" by default. It's off, with a warning, in Settings.
- It uses a normal phone browser user agent, the same one as the sign-in page.
- If Instagram asks for a "challenge" (a security check), Fitch stops and asks you to open the sign-in page again.

This lowers the risk but can't remove it. **This needs verification in real use.** Using a second account for downloads is the safest choice.

### Facebook stories: experimental

No open-source tool reads Facebook stories today. Fitch will try its own reader on the logged-in mobile site (`m.facebook.com`) in milestone 8. It may break when Facebook changes its pages. If it can't be made reliable, we'll leave it out and say so.

## 6. Security plan

Goal: **nobody outside your phone can get into Fitch, your downloads or your Instagram/Facebook sessions.** No app can promise "100%" security. These measures make Fitch very hard to attack, and the remaining risks are listed honestly in section 6.3.

### 6.1 Nothing to attack from outside

| Measure | What it means |
| --- | --- |
| **No server, no account, no cloud** | There is no Fitch website, database or login that anyone could hack. |
| **No open ports** | Fitch never listens for connections. It only makes outgoing HTTPS requests. |
| **Only two ways in** | The app icon and the "Share to Fitch" menu. Every other component is `exported="false"`. |
| **Shared links are checked** | A shared link must be `https://` and is only read as text. It can never run code or open files. |
| **HTTPS only** | A network security config blocks plain `http://` and does **not** trust user-installed certificates. So a fake Wi-Fi or a spy certificate can't read the traffic. |
| **No analytics, no ads, no crash upload** | Fitch sends nothing about you anywhere. Crash logs stay on the phone. |

### 6.2 Your data on the phone

| Measure | What it means |
| --- | --- |
| **Cookies encrypted** | AES-256-GCM with a key in the Android Keystore (hardware-backed on most phones). The key can't be copied out of the phone. |
| **Password never stored** | You type it on Instagram's or Facebook's own page. |
| **App lock** | Fingerprint, face or phone PIN when you open Fitch, and again after 1 minute in the background. |
| **Hidden screens** | `FLAG_SECURE` on Accounts and Settings: no screenshots, and the screen is blank in the recent-apps view. |
| **No backups of secrets** | `allowBackup="false"` and data-extraction rules, so sessions never go to Google Drive or another phone. |
| **No secrets in logs** | Cookies and tokens are never written to logs. Release builds remove debug logs. |
| **Temporary cookie files** | Created only inside the app's private folder during a job, then deleted. |
| **Sign out = wipe** | Sign out deletes the cookies, the in-app browser data and the temporary files. "Delete all data" in Settings removes everything. |
| **Engine updates checked** | yt-dlp and gallery-dl updates come only from their official GitHub releases over HTTPS. The SHA-256 checksum is checked when the project publishes one. |
| **Signed with your key** | Only APKs signed with your release key can update Fitch. The key is kept in GitHub Secrets, never in the repo. |
| **No secrets in the repo** | Like Tally: no keys, passwords or cookies are committed. |

### 6.3 Risks that remain (honest list)

- Someone who has your **unlocked phone and your fingerprint or PIN** can use Fitch, just like your other apps.
- A phone that is **rooted or infected** with malware can be read by that malware. Keep Android updated and install apps only from trusted places.
- **Instagram or Facebook** may log you out or ask for a security check. That is their system, not an attack on Fitch.
- yt-dlp and gallery-dl are open-source projects. Fitch trusts their official releases.

### 6.4 Security checks before each release

- Check the manifest: only the launcher and the share target are exported.
- Search the code and logs for cookie names (`sessionid`, `xs`, `c_user`) to make sure none are printed.
- Run tests: the cookie store encrypts and decrypts, and sign out leaves no files.
- Check the dependencies for known security problems (GitHub Dependabot).

## 7. Downloads and storage

- Files go to `Download/Fitch/Instagram/`, `Download/Fitch/Facebook/`, `Download/Fitch/YouTube/` and so on, saved through MediaStore. No broad storage permission is needed on Android 10 and newer.
- File names: `account – title – date.ext` (short and safe).
- Photos and videos also appear in the Gallery.
- Downloads keep running in the background with a foreground notification ("Downloading 2 of 5…").
- If the network drops, the job waits and tries again (up to 3 times).

## 8. Permissions

| Permission | Why |
| --- | --- |
| `INTERNET` | To download |
| `POST_NOTIFICATIONS` | Progress and done notifications (Android 13+) |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC` | Keep long downloads running |
| `USE_BIOMETRIC` | App lock |
| `WRITE_EXTERNAL_STORAGE` (Android 9 and older only) | Save files on old phones |

Fitch does **not** ask for contacts, location, camera, microphone, SMS or "read all files".

## 9. App size

yt-dlp, Python and ffmpeg are built in, so the APK is bigger than Tally. We'll build **one APK per processor type** (ABI splits). Your phone only needs the `arm64-v8a` APK. Expected size: roughly 30–70 MB. This needs verification in milestone 2.

## 10. Testing

- **Unit tests:** the link checker (which engine for which link), file names, the cookie store, quality choice, and reading yt-dlp/gallery-dl output.
- **Screen pictures:** Roborazzi screenshots of every screen in light and dark mode, like Tally.
- **Real tests on your phone:** a checklist per milestone (public reel, private post, story, carousel, Facebook video, YouTube 1080p, audio only).

## 11. Milestones

| # | Milestone | Result you can try |
| --- | --- | --- |
| 1 | **Skeleton** | App named Fitch with its own icon, Tally theme, bottom bar (Home, Downloads, Accounts, Settings), app lock, signed debug APK from GitHub Actions |
| 2 | **Engines** | yt-dlp + ffmpeg start on the phone. **Test** that gallery-dl runs on the bundled Python. If it doesn't, we switch to Fitch's own Kotlin readers for Instagram and Facebook. "Update engines" button |
| 3 | **First download** | Paste a YouTube or public reel link → preview → pick quality → file in `Download/Fitch/` with a notification |
| 4 | **Share menu + options** | "Share to Fitch" from any app, audio only (mp3/m4a/opus), quality presets |
| 5 | **Downloads screen** | Queue, progress, cancel, retry, history, open/share/delete |
| 6 | **Instagram sign-in + full Instagram** | Secure sign-in, private posts you follow, photo posts, carousels (choose items), stories, highlights |
| 7 | **Facebook** | Facebook sign-in, videos, reels, photos and albums |
| 8 | **Facebook stories (experimental)** | Own reader. Kept only if it works reliably |
| 9 | **Security review + release 1.0** | The section 6.4 checklist, engine auto-update, signed release APK on GitHub Releases |

## 12. Your one-time setup

1. **Release key:** create a signing key once (I'll give the exact command) and add it to the repo's GitHub Secrets, like Tally.
2. **Install:** download the APK from GitHub Releases and allow "Install unknown apps" for your browser or Files app, once.
3. **Sign in:** open Fitch → Accounts → sign in to Instagram and Facebook.

## 13. Legal note

Fitch is for personal use. Downloading from YouTube, Instagram and Facebook can go against their terms of use. Only download content you have the right to keep, and don't re-upload other people's content. Fitch's code is GPL-3.0, because it uses parts of Seal and youtubedl-android. The repo can stay private while the app is only for you.
