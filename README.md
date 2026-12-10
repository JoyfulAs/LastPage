# Last Page Lite (less access)

A version of Last Page with no accessibility access needed for blocking. The full version is on `main`.

- Permissions: Usage access (which app is in front) and Display over other apps (the block screen).
- Counts all time in TikTok, Instagram and YouTube, messages included, with seconds.
- After your daily limit, all three are covered until midnight. The block screen has Close, See messages (3 min, TikTok and Instagram), and +5 more minutes.
- Stats tab: 14-day graph and swipe counts.
- Optional video counter: an accessibility service that only hears "something scrolled" and cannot read the screen.
- Limit changes are recorded.
- Internet is used only to check this repo's releases and download updates. The download is checked against GitHub's SHA-256 before install.

## Known limits
- It cannot tell messages from videos, or Shorts from other YouTube. "See messages" opens a 3 minute pass in which time is not counted.
- Swipe counts are estimates. They also include scrolling in chats and feeds.
- Update checks need the repository to be public. Android always asks you to confirm an install.
- Not yet tested on a real phone. Some phones stop background apps: set battery use to Unrestricted if counting stops.

(Releases are named v0.NN; each is signed with the same saved key so it installs over the last.)
