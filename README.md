# Last Page

Android app that limits short-video scrolling.

- You choose a daily limit on first launch (TikTok + Instagram + YouTube Shorts combined).
- Time is counted on TikTok and Instagram outside messages, and on YouTube Shorts only.
- When it runs out: TikTok and Instagram are messages only, and Shorts are closed. Resets at midnight.
- Every limit change is recorded, with from, to, and increase or decrease.
- No internet permission. Data stays on the phone.

## Install
1. Download `LastPage.apk` from Releases and open it on your phone.
2. Open the app, choose a limit, then turn on "Last Page blocking" in Accessibility settings.
3. On Android 13+, if it is greyed out: App info > ⋮ > Allow restricted settings.

## Known limits
- Screen detection depends on each app's current layout and has not yet been tested on a real phone.
- You can turn the service off or uninstall the app at any time.
- Debug build, for testing only. Google Play has strict rules for accessibility services.

Build: GitHub Actions runs the tests and builds the APK on every push to main.
