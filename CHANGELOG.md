# Changelog

## [1.0.4]
- Fixed: sliding on the dock crashed the app (it looked like it jumped to the home screen)
- New: charging time tracking – live charging timer, speed (%/min), time to your unplug level and to 100%, wall/USB/wireless and fast/normal
- New: Sessions → ⚡ Charging: every charge with start → end %, time, speed and a graph; your usual 20% → 90% time; slow charges flagged
- New: exact screen time per app (h m s), times opened, share of total screen time, and a sort switch (Battery / Screen time / Background / Data)
- Downloaded update APKs are deleted automatically after the update installs (old leftovers too)

## [1.0.3]
- The always-on tracking notification can now be hidden in one tap (Home card or Settings → Notifications). Tracking keeps running
- Instead, one quiet, swipe-away summary each time you plug in: how long the battery lasted and the % used
- Session summary is now on by default

## [1.0.2]
- Fixed: sliding along the dock could send the app to the home screen (Android's gesture navigation). The dock now sits above your phone's gesture area, and its edges no longer trigger the "back" swipe

## [1.0.1]
- Fixed: titles and card headings were invisible (dark text on dark background) in dark mode
- New: step-by-step help when Android shows "App was denied access" for Usage access, with a button to open Plugo's App info

## [1.0.0]
First version of Plugo 🔋
- Charge-to-charge sessions: how long your battery ran, % used, drain per hour
- Live "running since" timer, estimated time left, comparison with your average
- Session history with a battery graph and the top apps of each session
- Wi-Fi vs mobile data: battery % used, time and data on each connection, per session
- Apps tab: screen time, background time and background data per app, with Tenglish restrict suggestions
- Only necessary alerts (low, critical, unplug at 90%) – max 3 a day, quiet at night, 300+ Tenglish messages
- Floating glass dock (Home · Sessions · Apps), separate Settings page with accordion sections
- In-app updates from GitHub Releases
- Tiny and light: no polling, no timers, no ads, no tracking
