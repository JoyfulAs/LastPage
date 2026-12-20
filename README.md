# Last Page Lite

An Android app that limits time spent in short-video apps. It counts the time you spend in TikTok, Instagram, YouTube and any other apps you add, and blocks them with a full-screen overlay once your daily limit is used.

Foreground detection uses an accessibility service configured with canRetrieveWindowContent=false. It records only the active app's package name from window-state events; it does not retrieve screen content, text, or messages.

## Features

- **Daily limit.** One limit for all locked apps together, chosen on first launch. Lowering the limit applies at once; raising it applies from the next day. Every change is logged.
- **Sets.** Split the limit into equal sets. When a set is used up you start the next one from inside Last Page. Once any time is used in a day, the number of sets can only be raised.
- **Locked apps.** TikTok, Instagram and YouTube are always locked. Other apps can be added or removed.
- **First session of the day.** The first session in each main app ends after a time you choose, which must be below 15% of the daily limit.
- **Extra time.** "Add 5 minutes" waits before it works, and each use that day waits 5% longer than the last.
- **Bedtime lock and breaks.** Block all locked apps overnight, or for 1, 3 or 8 hours. Neither can be changed or cancelled while active.
- **Quests.** A task list with optional times and reminders. Finished quests are deleted after a day, unfinished ones six days after their date. The current quest is shown on the block screen.
- **Statistics.** 14-day chart, 7-day summary, usage by hour, daily streak, and the reasons you gave for opening apps.
- **Backup.** Export history as text and restore it on a fresh install.
- **Widget.** Time left and the current quest on the home screen.
- **Languages.** English and Arabic, chosen on first launch.
- **Updates.** Checks this repository's releases and installs a newer build after verifying its SHA-256 checksum.

## Permissions

| Permission | Purpose |
| --- | --- |
| Usage access | Count usage time and provide a fallback foreground signal. |
| Display over other apps | Show the block screen. |
| Accessibility — foreground monitoring | Detect window changes and read only the active app package name. Window content retrieval is disabled. |
| Notifications (optional) | Quest reminders. |
| Install unknown apps | Install updates from GitHub. |
| Internet | Check for updates only. |

While a block screen is showing, the media volume is muted so that apps ignoring audio focus stay silent. It is restored when the screen closes.

## Build

Requires JDK 17 and Gradle 8.9.

```
gradle testDebugUnitTest assembleDebug
```

Pushes to `fix/accessibility-foreground-guard` run unit tests and build the separate-install guard-test APK. Its branch-specific signing key is reused from the GitHub Actions cache for subsequent builds on that branch.

## Privacy

All data stays on the device in app preferences. The only network request is the update check to `api.github.com`.
