# Loose Ends

An Android app that keeps one list of the people waiting for a reply, across Google Messages, Instagram, Discord, Slack and
LinkedIn. I kept forgetting to answer messages in the apps I open least, so this puts whoever has waited longest at the top.

<p>
  <img src="docs/list.png" width="250" alt="A list of waiting chats, longest wait first, with a line marking 12 hours">
  <img src="docs/line.png" width="250" alt="The line being dragged, showing 24 hours in large text">
  <img src="docs/replied.png" width="250" alt="A chat asking whether you replied, with Not yet and Yes buttons">
</p>

*Demo data from a test app. On a phone, each chat shows the real icon of the app it came from.*

## What it does

- Lists direct messages and group chats in one place, longest wait first.
- Marks chats overdue once they cross a line, which you drag to anywhere from 15 minutes to 4 days.
- Opens the original app when you tap a chat, then asks whether you replied when you come back.
- Reminds you once an hour, only while someone is waiting.
- Filters out login codes and notifications that aren't messages, and lets you correct its mistakes.
- Works entirely on the phone, with no internet permission. See [PRIVACY.md](PRIVACY.md).

## How it works

Most of these apps offer no practical way for a personal app to read your messages, so Loose Ends uses Android's notification
access instead. That shaped most of the design:

- **Apps repost the same notification often.** A chat marked done comes back only when a newer message arrives, not when an
  old notification is shown again.
- **Apps label notifications differently.** Anything that doesn't look like a message goes to a "Skipped" list, where one tap
  includes that type from then on.
- **Several limits can fall between the same two chats.** The line fans those out as you drag, so every setting is reachable.

The decision logic has no Android dependencies and is covered by unit tests.

| File | Role |
|---|---|
| `Rules.kt` | What counts as a message, and when a done chat comes back |
| `Line.kt` | The movable overdue line |
| `Listener.kt` | Turns Android notifications into chats |
| `Store.kt` | On-device SQLite storage |
| `Reminders.kt` | The hourly alarm |
| `Inbox.kt`, `MainActivity.kt` | The interface, in Jetpack Compose |
| `testsender/` | Emulator-only stand-in for the messaging apps |

## Install

Needs Android 12 or newer. Download the APK from the [latest release](../../releases/latest), open it on the phone, and follow
the setup screen. If the notification access switch is greyed out, open App info, tap the three dots, and choose Allow
restricted settings.

## Build

Needs JDK 17 or newer and the Android SDK (platform 36).

    ./gradlew :app:testDebugUnitTest :app:assembleRelease
    adb install -r app/build/outputs/apk/release/app-release.apk

Builds are signed with the debug key of the computer that makes them, so your own build won't install over the released one.
The app ID is still `app.owed`, from the project's first name.

## Limitations

- It sees only messages that trigger a notification, from the time it is installed.
- It can't tell when you reply elsewhere, so you mark chats done yourself.
- After the app or phone restarts, older chats may open the app rather than the exact conversation.
- Tested mainly on an Android 16 emulator, with the real Google Messages and stand-ins for the other apps.
- A Google Play release would need changes: Play limits exact alarms to clock and calendar apps.

## License

[MIT](LICENSE). The typeface and libraries have their own licenses, listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
Not affiliated with any of the messaging apps it supports.
