# Fitch — Android downloader app plan

Plan date: 19 Dec 2026
Status: **version 1.0.0 built** (19 Dec 2026). All milestones are in the code; it still needs testing on a real phone (see section 15).

Fitch is a personal Android app, written in Kotlin, that downloads videos, audio, photos and stories from links. Everything runs on the phone. There is **no server**, no hosting and no monthly cost. It is for one person only (the owner) and is installed from GitHub Releases, not Google Play.

The design is the same as **Tally** (the gmail-budget-tracker app): the same colours, fonts, icons, glass cards and dark mode. The download engine is based on parts of **Seal** (github.com/JunkFood02/Seal, GPL-3.0).

## 1. What the app does

- **Share a link** from any app (YouTube, Instagram, Facebook, TikTok, X and others) to Fitch, or paste one.
- A **small popup** opens over that app and shows the title, thumbnail, type (video, audio, photo), quality, format and file size, so you choose before downloading (section 3).
- Downloads **video**, **audio only** (mp3, m4a, opus) or **photos**.
- **Instagram:** posts, carousels (many photos or videos in one post), reels, stories, highlights, and profile photos. It works for **private accounts you follow**, once you sign in.
- **Facebook:** videos, reels, photos and albums. Stories are **experimental** (see section 6).
- Design: the same as Tally. Mock-ups of the popup and home screen are on the design canvas linked in section 3.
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
| Photos and stories engine | **Fitch's own Kotlin readers** for Instagram and Facebook (the planned fallback). gallery-dl was not used: it needs extra Python libraries that the bundled Python doesn't have |
| Network | OkHttp, HTTPS only |
| Images | Coil |
| Secure storage | Android Keystore (AES-256-GCM), the same `SecretBox` as Tally |
| App lock | AndroidX Biometric, the same lock screen as Tally |
| Minimum Android | Android 10 (API 29), so files are saved with no storage permission |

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
        ├── instagram.com posts, reels, stories, highlights (signed in) → Fitch Instagram reader
        ├── facebook.com photos, albums, stories → Fitch Facebook reader (best effort)
        └── everything else (YouTube, reels, TikTok, …) → yt-dlp
                         ↓
                    ffmpeg (join / convert)
                         ↓
                Download/Fitch/ + notification + history
```

yt-dlp can be **updated inside the app**, without a new APK. This matters because Instagram, Facebook and YouTube change often.

## 3. Share popup (the main way to use Fitch)

Design canvas (4 screens): https://claude.ai/artifact/MHkAfq4fK2hGiL1B1hom4T

You don't open Fitch first. In YouTube, Instagram, Facebook or any app, tap **Share → Fitch**. A **small popup** slides up **over that app**, so you never leave what you were watching. When the download starts, the popup closes and the download keeps going in a notification.

### 3.1 How it is built

- A separate `ShareActivity` with a see-through theme (`Theme.Fitch.Popup`). It receives only `ACTION_SEND` with `text/plain`, the normal Share menu. This is one of the only two ways into the app (see section 7.1).
- It shows a Compose bottom sheet in Tally's style: glass sheet, 33 dp top corners, grab handle, dimmed app behind.
- It takes the first `https://` link from the shared text. Apps often add other words around the link, so Fitch finds it.
- `excludeFromRecents="true"` and its own task, so the popup doesn't stay in the recent-apps list.
- If the app lock is on and Fitch was locked, the popup asks for your fingerprint first.
- It opens in under 1 second with a short "Reading link…" shimmer, while yt-dlp or a Fitch reader reads the link in the background.

### 3.2 What the popup shows

**Top row:** thumbnail (with length for videos), title, account name, a source chip (YouTube / Instagram / Facebook…), a lock icon for private accounts, and a close (X) button.

**Type tabs:** **Video · Audio · Photo**. Only types the link really has are active. For example, Photo is greyed out for a YouTube video.

**Video tab:**
- Quality chips with the **file size under each**: 2160p, 1440p, 1080p, 720p, 480p, 360p (only those the video has).
- A hint, for example "Best for your phone: 1080p".
- Format: **MP4 · WEBM · MKV**.

**Audio tab:**
- Bitrate chips with sizes: 320k, 256k, 128k.
- Format: **MP3 · M4A · OPUS**.

**Instagram / Facebook posts with many items (carousel, album, stories):**
- A grid of all items with tick boxes. Videos show their length, and stories show their age ("3h").
- "Select all / Clear", and a count like "4 of 6 selected · 3 photos, 1 video".
- Quality: Original (photos JPG, videos MP4).

**Info card:** file size, details (for example "H.264 + AAC" or "MP3 · 320 kbps"), and where it saves (for example `Download/Fitch/YouTube`).

**Remember this choice for YouTube** (per site). When it's on, the next share from that site can skip the popup and start at once. A long press on the notification brings the popup back.

**Big button:** "Download · 148 MB" or "Download 4 items · 22.1 MB". Below it, a small "More options in Fitch" link (subtitles, playlist, file name).

**Green note** for private accounts: "Private account — using your Instagram sign-in, kept encrypted".

### 3.3 Popup states

| State | What you see |
| --- | --- |
| Reading link | Shimmer placeholders, then the details (usually 1–4 seconds) |
| Ready | Tabs, quality, format, info card, Download button |
| Downloading | Progress bar, "92 of 148 MB · 4.1 MB/s · 14 s left", **Cancel** and **Hide** |
| Done | Green tick, "Saved · 148 MB", folder, **Open** and **Share**. It closes by itself after 3 seconds |
| Sign in needed | "This post is from a private account. Sign in once in Fitch, then share it again." **Sign in** |
| Not supported / error | A plain-language reason ("This link has no video or photos", "No internet") and **Try again** |

Notification while downloading: "Fitch · Downloading 2 of 4 · 62%", with **Cancel**. When it's done: "Saved", with **Open**.

## 4. App screens (Tally style)

1. **Home:** a "Link" field with a Paste button and **Check link** (this opens the same popup), "Now" (running downloads), "Recent" (last downloads), and an "Engines up to date" badge.
2. **Downloads:** running, waiting, done and failed tabs. Tap an item to open, share or delete the file.
3. **Accounts:** Instagram and Facebook cards: "Signed in as @name", "Sign out", "Session last checked".
4. **Settings:** default quality and format per site, "Remember choice" per site, audio format, save folder, engine updates (Stable / Nightly), app lock, "Delete all data".

Bottom bar: **Home · Downloads · Accounts · Settings** (Tally's glass bar).

## 5. Parts reused from Tally and Seal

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

## 6. Instagram and Facebook login (private accounts)

### How sign-in works

1. In **Accounts**, tap "Sign in to Instagram" (or Facebook).
2. Fitch opens the **official** `https://www.instagram.com/accounts/login/` (or `https://m.facebook.com/login/`) page inside the app.
3. You type your username, password and two-factor code **on Instagram's own page**. Fitch does not read or save your password.
4. After sign-in, Fitch keeps only the **session cookies** (for Instagram: `sessionid`, `csrftoken`, `ds_user_id`; for Facebook: `c_user`, `xs`). They are encrypted with the Android Keystore right away.
5. The in-app browser data is then cleared. The cookies exist only in Fitch's encrypted store.
6. When a download needs them, Fitch decrypts the cookies in memory, writes a temporary cookie file inside the app's private folder for yt-dlp, and deletes it as soon as the job ends.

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

## 7. Security plan

Goal: **nobody outside your phone can get into Fitch, your downloads or your Instagram/Facebook sessions.** No app can promise "100%" security. These measures make Fitch very hard to attack, and the remaining risks are listed honestly in section 7.3.

### 7.1 Nothing to attack from outside

| Measure | What it means |
| --- | --- |
| **No server, no account, no cloud** | There is no Fitch website, database or login that anyone could hack. |
| **No open ports** | Fitch never listens for connections. It only makes outgoing HTTPS requests. |
| **Only two ways in** | The app icon and the "Share to Fitch" menu. Every other component is `exported="false"`. |
| **Shared links are checked** | A shared link must be `https://` and is only read as text. It can never run code or open files. |
| **HTTPS only** | A network security config blocks plain `http://` and does **not** trust user-installed certificates. So a fake Wi-Fi or a spy certificate can't read the traffic. |
| **No analytics, no ads, no crash upload** | Fitch sends nothing about you anywhere. Crash logs stay on the phone. |

### 7.2 Your data on the phone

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
| **Engine updates from the source** | yt-dlp updates come only from yt-dlp's official GitHub releases over HTTPS, through youtubedl-android's updater. |
| **Signed with your key** | Only APKs signed with your release key can update Fitch. The key is kept in GitHub Secrets, never in the repo. |
| **No secrets in the repo** | Like Tally: no keys, passwords or cookies are committed. |

### 7.3 Risks that remain (honest list)

- Someone who has your **unlocked phone and your fingerprint or PIN** can use Fitch, just like your other apps.
- A phone that is **rooted or infected** with malware can be read by that malware. Keep Android updated and install apps only from trusted places.
- **Instagram or Facebook** may log you out or ask for a security check. That is their system, not an attack on Fitch.
- yt-dlp is an open-source project. Fitch trusts its official releases.

### 7.4 Security checks before each release

- Check the manifest: only the launcher and the share target are exported.
- Search the code and logs for cookie names (`sessionid`, `xs`, `c_user`) to make sure none are printed.
- Run tests: the cookie store encrypts and decrypts, and sign out leaves no files.
- Check the dependencies for known security problems (GitHub Dependabot).

## 8. Downloads and storage

- Files go to `Download/Fitch/Instagram/`, `Download/Fitch/Facebook/`, `Download/Fitch/YouTube/` and so on, saved through MediaStore. No broad storage permission is needed on Android 10 and newer.
- File names: `account – title – date.ext` (short and safe).
- Photos and videos also appear in the Gallery.
- Downloads keep running in the background with a foreground notification ("Downloading 2 of 5…").
- If the network drops, the job waits and tries again (up to 3 times).

## 9. Permissions

| Permission | Why |
| --- | --- |
| `INTERNET` | To download |
| `POST_NOTIFICATIONS` | Progress and done notifications (Android 13+) |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC` | Keep long downloads running |
| `USE_BIOMETRIC` | App lock |
| `WRITE_EXTERNAL_STORAGE` (Android 9 and older only) | Save files on old phones |

Fitch does **not** ask for contacts, location, camera, microphone, SMS or "read all files".

## 10. App size

yt-dlp, Python and ffmpeg are built in. Measured on the 1.2.0 build: **28.6 MB** for `arm64-v8a` and **26.5 MB** for `armeabi-v7a`. FFmpeg (36 MB) was removed in 1.2.0: video and audio are joined by Android's own MediaMuxer, and audio is saved as the site sends it (M4A or Opus, no MP3). There is no universal APK.

### Speed (1.1.0)

- **Turbo downloads** (on by default, switch in Settings): aria2c downloads each file over 16 connections. If aria2c fails, the same download finishes the normal way and Turbo is skipped for 3 days.
- **Download now**: while the popup reads the qualities, a button starts the download at once with your usual choice. YouTube titles and pictures show in under a second (YouTube oEmbed).
- **Remember this choice**: the download starts the moment you share, without waiting for the options.
- Without Turbo: YouTube files are split into parts and 8 parts download at once.
- The download reuses what the popup already read (`--load-info-json`), so the site is read only once.
- yt-dlp keeps YouTube's player files in a cache, so later YouTube links start faster.
- R8 code optimisation makes the app's screens smoother.

## 11. Testing

- **Unit tests:** the link checker (which engine for which link), file names, the cookie store, quality choice, and reading yt-dlp/gallery-dl output.
- **Screen pictures:** Roborazzi screenshots of every screen in light and dark mode, like Tally.
- **Real tests on your phone:** a checklist per milestone (public reel, private post, story, carousel, Facebook video, YouTube 1080p, audio only).

## 12. Milestones

All nine milestones are in version 1.0.0. Milestone 8 (Facebook stories) is best effort.

| # | Milestone | Result you can try |
| --- | --- | --- |
| 1 | **Skeleton** | App named Fitch with its own icon, Tally theme, bottom bar (Home, Downloads, Accounts, Settings), app lock, signed debug APK from GitHub Actions |
| 2 | **Engines** | yt-dlp + ffmpeg start on the phone. **Test** that gallery-dl runs on the bundled Python. If it doesn't, we switch to Fitch's own Kotlin readers for Instagram and Facebook. "Update engines" button |
| 3 | **Share popup + first download** | Share a YouTube or public reel link → the popup opens over the app → Video tab, quality chips with sizes, format, info card → Download → progress, done state, notification, file in `Download/Fitch/` |
| 4 | **Popup: full options** | Audio tab (MP3/M4A/OPUS, bitrates), "Remember this choice" per site, error and "Sign in needed" states, Home "Check link" opens the same popup |
| 5 | **Downloads screen** | Queue, progress, cancel, retry, history, open/share/delete |
| 6 | **Instagram sign-in + full Instagram** | Secure sign-in, private posts you follow, photo posts, the popup's item grid for carousels and stories (tick the items you want), highlights |
| 7 | **Facebook** | Facebook sign-in, videos, reels, photos and albums |
| 8 | **Facebook stories (experimental)** | Own reader. Kept only if it works reliably |
| 9 | **Security review + release 1.0** | The section 7.4 checklist, engine auto-update, signed release APK on GitHub Releases |

## 13. Your one-time setup

1. **Release key:** create a signing key once (I'll give the exact command) and add it to the repo's GitHub Secrets, like Tally.
2. **Install:** download the APK from GitHub Releases and allow "Install unknown apps" for your browser or Files app, once.
3. **Sign in:** open Fitch → Accounts → sign in to Instagram and Facebook.

## 14. Legal note

Fitch is for personal use. Downloading from YouTube, Instagram and Facebook can go against their terms of use. Only download content you have the right to keep, and don't re-upload other people's content. Fitch's code is GPL-3.0, because it uses parts of Seal and youtubedl-android. The repo can stay private while the app is only for you.

## 15. What was built in 1.0.0, and what still needs checking

**Built and checked while building:**
- The app compiles, and the signed release APKs build and pass `apksigner verify`.
- 19 unit tests pass: link reading, yt-dlp output, format options, Instagram and Facebook page reading, cookie files, file names.
- Security check of the built APK: only the app icon and the Share target are open to other apps (WorkManager's job service is open only to the Android system). Backups are off, plain HTTP is off, user-installed certificates are not trusted, and nothing is logged.

**Not checked yet (needs your phone):**
- No Android phone or emulator was available while building, so the app has not run on a real device yet.
- The Instagram and Facebook readers use the same web addresses that instagram.com and facebook.com use in a browser. They were tested only against sample data. They need a real signed-in test and may need fixes.
- Facebook stories are the least certain part.

**Test checklist for 1.0.0:**
1. YouTube video → Share → Fitch → 1080p MP4 → file in Download/Fitch/YouTube.
2. Same video → Audio → MP3 320k → file in Music/Fitch.
3. Public Instagram reel, before signing in.
4. Sign in to Instagram → a private post you follow → photo carousel → pick 2 items.
5. An Instagram story and a highlight.
6. Facebook video or reel, a Facebook photo, then a Facebook story.
7. Cancel a running download, then Retry it.
8. App lock: leave Fitch for more than a minute and come back.
