# TFiles

A Material 3 Expressive file manager for Android 11 and up that opens where you need it: Downloads, newest first.

**[Download the latest APK](https://github.com/Ezmanw/TFiles/releases/download/latest/TFiles.apk)**

## What it does

- Opens in Downloads, or any folder you pick with **Start here** in a folder's menu. Your sort order is remembered.
- Only ever has one copy open. Opening it again takes you back to where you were.
- Shows each APK's icon and version, and whether it's new, an update or already installed. Install from the list, several at once if you like. Handles `.apks`, `.xapk` and `.apkm` bundles too (OBB files inside an `.xapk` aren't copied).
- Extracts zips you share to it from other apps, into a new folder or straight into Downloads, and can install the apps inside when it's done.
- Tap the **Folders** heading to tuck a place's folders away.
- New downloads appear by themselves.
- Copy, move, rename, delete, share, zip, unzip, search, pin folders, list or grid.
- Uses your wallpaper colours, a themed icon, and predictive back.

## Shizuku

Optional. With [Shizuku](https://shizuku.rikka.app) running, TFiles can open `Android/data` and `Android/obb`, and install apps without Android's confirmation. Connect it under **Places → Settings**.

## Building

`./gradlew assembleRelease`, with JDK 17 or newer. Every push to `main` is tested, built and published to the `latest` release by [the workflow](.github/workflows/build.yml), which also tries the APK on an emulator.

### Signing

Builds are signed with `signing/public.keystore`. It's in this public repository so that updates install over each other, which also means anyone could sign an APK that Android accepts as an update. Only install TFiles from this repository's releases.

To use a private key, add these repository secrets: `SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD`. Uninstall TFiles once when you switch.
