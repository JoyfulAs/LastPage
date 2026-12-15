# Last Page Lite (less access)

A version of Last Page that needs no accessibility access. The full version is on `main`.

- Permissions: Usage access (which app is in front) and Display over other apps (the block screen).
- Counts all time in TikTok, Instagram and YouTube, messages included, with seconds.
- After your daily limit, all three are covered until midnight. The block screen has Close, See messages (3 min, TikTok and Instagram), and +5 more minutes.
- Stats tab: 14-day graph.
- No accessibility service. The video counter was removed because Play Protect blocks sideloaded apps that ask for it.
- Limit changes are recorded.
- Internet is used only to check this repo's releases and download updates. The download is checked against GitHub's SHA-256 before install.

## Known limits
- It cannot tell messages from videos, or Shorts from other YouTube. "See messages" opens a 3 minute pass in which time is not counted.
- Update checks need the repository to be public. Android always asks you to confirm an install.
- Not yet tested on a real phone. Some phones stop background apps: set battery use to Unrestricted if counting stops.

(Releases are named v0.NN; each is signed with the same saved key so it installs over the last.)

## v0.08

- TikTok, Instagram and YouTube are always locked and cannot be removed in the app.
- First-opening limit: the first session of each day in each of those apps ends after a number of minutes you choose, always under 15% of your daily limit.
- The language is chosen on first launch and can be changed in Settings.
- Durations no longer show zero units (for example `2h 30m`, not `2h 30m 0s`).

## v0.09

- Quests: a to-do list. Write tomorrow's tasks tonight and pick a time. Finished quests are deleted a day after they are finished; unfinished ones 6 days after their day.
- The block screen shows the current quest and the other unfinished quests for today.
- Redesigned block screen (rounded cards and buttons, one line of numbers, Arabic right-to-left layout).

## v0.10

- Changing the number of sets during the day can no longer open more time than is already open. The daily total is split evenly across the sets.
- Sets stepper with a minus on the left and a plus on the right; quick buttons 1, 3 and 5.

## v0.12

- Changing the number of sets can no longer open more time today, even when the new sets are longer than the time already open. The rest of the set is held back until you press "Continue set" in Last Page.

## v0.13

- Quest reminders: a notification at the time you chose for a quest (needs the notifications permission and the guard service running).
- "+5 more minutes" waits 30 seconds first, both on the block screen and in the app.
- Weekly summary on the Stats tab: total, daily average, days within the limit, time under the limit, most used app, quests finished, and change against the week before.

## v0.14

- Once any time is used today, the number of sets can only be raised, not lowered, until the next day.

## v0.15

- Once the whole daily total is used, no more sets are offered; only the extra minutes you added with "+5 minutes" remain.

## v0.16

- Bedtime lock between two times each night; it can only be changed while it is not active.
- Raising the daily limit starts tomorrow. Lowering applies at once.
- Break: lock all apps for 1, 3 or 8 hours; it cannot be cancelled.
- Streak of days under the limit, and the best streak.
- Note to future you, shown on the block screen.
- Mark the current quest finished from the block screen.
- Breathing prompt during the 30 second wait before "+5 more minutes".
- Backup and restore (restore works only on a fresh install).
- Stats: busiest hours chart and a count of why you opened apps.
- A question on the first opening of each app each day (can be turned off).
- Home screen widget: time left and the current quest.
- Arabic wording and number agreement corrected.

## v0.17

- "See messages" can be used 2 times a day. This is fixed and not a setting.
- Each "+5 more minutes" today waits 5% longer than the one before (30 s, 32 s, ... about 80 s by the 20th).
- The block screen turns the music volume down while it is showing (TikTok ignores audio focus), and puts it back when it goes away. Needs no extra permission.
