# Fitch — downloader (Android)

A personal Android app, written in Kotlin with Jetpack Compose, that downloads videos, audio, photos and stories from YouTube, Instagram, Facebook and many other sites. Everything runs on the phone: there is no server.

- Full plan: [docs/PLAN.md](docs/PLAN.md)
- Design: the same design system as Tally (gmail-budget-tracker).
- Download engine based on Seal by JunkFood02 (GPL-3.0), using yt-dlp (through youtubedl-android) and Android's own MediaMuxer, plus Fitch's own Instagram and Facebook readers.

## What it does

- Share a link to Fitch from any app: pick video, sound or photos and the quality, and the file is saved.
- Instagram and Facebook posts, stories and highlights with your own sign-in (kept encrypted on the phone).
- Several links at once, YouTube playlists and subtitles, pause and resume, Wi-Fi only, your own save folder.
- A gallery of your downloads with search, filters and Undo.

## Tests

Every push runs the unit tests and a release build, and **Phone test** runs Fitch in an Android 11 and an Android 14 emulator: joining video and sound, a fresh install, the share popup and a whole download. Its screenshots are attached to each run.

Signed release APKs are on the [Releases page](https://github.com/chanuka789/Downloader/releases). Install `Fitch-<version>-arm64-v8a.apk` on almost any modern phone.

## Building a release

Push a tag like `v1.0.1`, or run **Release APK** from the Actions tab. It needs four repository secrets: `FITCH_KEYSTORE_BASE64`, `FITCH_KEYSTORE_PASSWORD`, `FITCH_KEY_ALIAS`, `FITCH_KEY_PASSWORD`. No key or password is stored in this repository.

## Licence

GPL-3.0 (see LICENSE), because it uses code from Seal and youtubedl-android.

- Design canvas: https://claude.ai/artifact/MHkAfq4fK2hGiL1B1hom4T
