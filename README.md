# Loose Ends

Pools incoming messages from Google Messages, Instagram, Discord, Slack and LinkedIn into one list, longest-waiting first.
Reads notifications only. No account, server or internet permission.

- Tap a chat to open it. Tap its circle to mark it done. Press and hold to ignore it.
- Drag either end of the line to change when a chat counts as overdue.
- Reminder: hourly while anything is waiting.

## Build and install

Needs JDK 17 or newer and the Android SDK (platform 36). Raise `versionCode` in `app/build.gradle.kts` for each update.

    ./gradlew :app:testDebugUnitTest :app:assembleRelease
    adb install -r app/build/outputs/apk/release/app-release.apk

## Code

- `Rules.kt`: what counts as a message, and when a done chat comes back (unit tested)
- `Listener.kt`: turns Android notifications into chats
- `Store.kt`: on-device database
- `Reminders.kt`: hourly alarm
- `Inbox.kt`: the main list and its motion
- `Line.kt`: the movable overdue line (unit tested)
- `MainActivity.kt`: setup, settings and theme
- `testsender/`: emulator-only fake messaging app

## Before sharing

Releases are signed with the debug key of the computer that builds them, so an update only installs over a build from the same
computer. Create a private signing key before sharing; changing it later means reinstalling, which clears saved chats.
Google Play limits `USE_EXACT_ALARM` to clock and calendar apps, so a Play release needs a looser reminder.

The typeface is Saira, under the SIL Open Font License (`app/src/main/assets/saira_license.txt`).

The app ID and package are still `app.owed`, the original name. Changing the ID would make Android treat updates as a different app.
