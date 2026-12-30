# Hearth for Android

The Android app for [Hearth](https://github.com/dain98/hearth), a self-hosted app for people who share a home. It does what the web app does: chores, money, supplies, notes and house settings. It also has:

- **Receipts from the camera, your photos, or another app's Share menu**, read on the phone unless the house uses a vision model.
- **Daily reminders** without ntfy. Turn them on under House.
- **The last version of the house when you're offline.** You can read it, but changes need a connection.

## Install it

1. On your phone, download the `.apk` file from the [latest release](https://github.com/dain98/hearth-android/releases/latest).
2. Open it, and allow your browser to install apps if Android asks.
3. Enter the address you open Hearth at, or paste an invite link.

It needs Android 8 or newer and a Hearth server the phone can reach.

To update, install the newer file over the old one. [Obtainium](https://obtainium.imranr.dev) can do that for you: add this repo's address to it.

## Build it

You need JDK 21 and the Android SDK.

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew lintDebug testDebugUnitTest
test/app.sh                    # the whole app, on a running emulator, against a new Hearth in Docker
```

Release builds are unsigned unless there's a `keystore.properties` in this folder with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Keep that key safe: phones only accept updates signed with the same one. Try a receipt in each release build, because shrinking has broken the text reader before without breaking the build.

## How it works

- `core` has the rules that must match the server: splits, percentages, schedules, receipts. Its tests are the same cases as `test/shared.test.ts` in the server's repo. Change both together.
- `data` has the connection. The server answers every change with the whole house, so `Hearth.kt` keeps one copy and replaces it. Changes are sent at most once, even if the connection drops.
- `ui` has the screens.

The sign-in is kept in the app's private storage, isn't backed up, and is only sent to the address it came from. Receipt photos go only to your Hearth server, and on to its vision model if one is set up. Google's usage reporting in the text reader is removed.

## License

[MIT](LICENSE). The typeface is Zilla Slab, with its digits changed by `tools/font.py`, and has [its own license](licenses/ZillaSlab-OFL.txt).
