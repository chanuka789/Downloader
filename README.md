# Fitch — downloader (Android)

A personal Android app, written in Kotlin with Jetpack Compose, that downloads videos, audio, photos and stories from YouTube, Instagram, Facebook and many other sites. Everything runs on the phone: there is no server.

- Full plan: [docs/PLAN.md](docs/PLAN.md)
- Design: the same design system as Tally (gmail-budget-tracker).
- Download engine based on Seal by JunkFood02 (GPL-3.0), using yt-dlp and ffmpeg (through youtubedl-android), plus Fitch's own Instagram and Facebook readers.

## Status

Version 1.0.0 is built: share popup, video/audio/photo downloads, Instagram and Facebook sign-in, downloads list, app lock. It still needs its first test on a real phone (see the checklist at the end of the plan).

Signed release APKs are on the [Releases page](https://github.com/chanuka789/Downloader/releases). Install `Fitch-<version>-arm64-v8a.apk` on almost any modern phone.

## Building a release

Push a tag like `v1.0.1`, or run **Release APK** from the Actions tab. It needs four repository secrets: `FITCH_KEYSTORE_BASE64`, `FITCH_KEYSTORE_PASSWORD`, `FITCH_KEY_ALIAS`, `FITCH_KEY_PASSWORD`. No key or password is stored in this repository.

## Licence

GPL-3.0 (see LICENSE), because it uses code from Seal and youtubedl-android.

- Design canvas: https://claude.ai/artifact/MHkAfq4fK2hGiL1B1hom4T
