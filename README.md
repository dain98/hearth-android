# Hearth for Android

The Android app for [Hearth](https://github.com/dain98/hearth), a self-hosted app for people who share a home. It does what the web app does: chores, money, supplies, notes and house settings. It also has:

- **Receipts from the camera, your photos, or another app's Share menu.** If your house uses a vision model, choose whether to send each photo or read it only on this phone. On older servers that can't verify the service, the phone reads receipts locally.
- **Daily reminders and optional activity alerts** without ntfy. Turn on **Remind me on this phone** under **House**.
- **The last version of the house when you're offline.** Payment handles and reminder addresses stay out of the saved copy. Changes and loading older spending need a connection.

## Install it

1. On your phone, download the `.apk` file from the [latest release](https://github.com/dain98/hearth-android/releases/latest).
2. Open it, and allow your browser to install apps if Android asks.
3. Enter the address you open Hearth at, or paste an invite link.

It needs Android 8 or newer and a Hearth server the phone can reach.

You can update the phone before the server. On servers with [the new spending and editing safeguards](https://github.com/dain98/hearth/pull/16), reopen an item if someone changed it while you were editing. If a purchase or payment loses its reply, retry in the same form so it counts only once. On older servers, check Money first. Use **Show older spending** to see past the newest 50 entries.

To update, install the newer file over the old one. [Obtainium](https://obtainium.imranr.dev) can do that for you: add this repo's address to it.

## Notifications

On an up-to-date server, open **House → Notifications**. Choose what goes in your daily reminder (today’s chores, unfinished chores from yesterday and low supplies). You can also ask about new expenses, monthly bills, payments and edits that involve you, changes to your turns, completed or reopened chores, restocks, items running out and changes to house notes. These extra alerts are off by default. You won’t get alerts for your own actions.

Your choices apply to your devices and ntfy, but don’t turn delivery on. To use ntfy, set your topic under **House → You and how you get paid**. Using both can give you two copies.

The phone checks for activity about every 15 minutes when you opt in. Android can delay checks. The phone starts with new activity, not the backlog, and can catch up on the last 30 alerts from the past day when it reconnects. Alerts leave out names, amounts and note text. Daily reminders can still use the offline copy of the house. Older servers keep the original daily reminder.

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
- `data` has the connection. `Hearth.kt` keeps the latest house and loads older spending on request. It never automatically resends changes if the connection drops.
- `ui` has the screens.

The sign-in is kept in the app's private storage, isn't backed up, and is only sent to the address it came from. Reading on this device only doesn't upload the chosen photo. Saving an attached photo shares it with the house, and servers with History keep it there after deletion. Google's usage reporting in the text reader is removed.

## License

[MIT](LICENSE). The typeface is Zilla Slab, with its digits changed by `tools/font.py`, and has [its own license](licenses/ZillaSlab-OFL.txt).
