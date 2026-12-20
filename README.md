# Last Page

Android app that limits short-video scrolling.

- You choose a daily limit on first launch (TikTok + Instagram + YouTube Shorts combined).
- Time is counted on TikTok and Instagram outside messages, and on YouTube Shorts only.
- When it runs out: TikTok and Instagram are messages only, and Shorts are closed. Resets at midnight.
- Every limit change is recorded, with from, to, and increase or decrease.
- No internet permission. Data stays on the phone.

## Install

1. Download \`LastPage.apk\` from Releases and open it on your phone.
2. Open the app, choose a limit, then turn on "Last Page blocking" in Accessibility settings.
3. On Android 13+, if it is greyed out: App info > ⋮ > Allow restricted settings.

## Protection behavior

- The accessibility service checks target-app screen changes immediately and keeps a 500 ms watchdog as a fallback.
- When a limit is reached, TikTok and Instagram are redirected to messages where the inbox can be identified; otherwise the app returns Home. YouTube Shorts returns Home.
- The service keeps a short grace period for temporary Android accessibility-tree gaps. It does not lock Android Settings, prevent the user from disabling Accessibility, or prevent uninstalling the app.

## Known limits

- Screen detection depends on each app's current layout and still needs real-device testing after app updates.
- Android can stop or disable an accessibility service; Last Page cannot guarantee enforcement while the service is off.
- Debug build, for testing only. Google Play has strict rules for accessibility services.

Build: GitHub Actions runs the tests and builds the APK on pushes to main.
