# App limits

Me > App limits. Each chosen app may be used a set number of minutes a day (15, 30, 45 or 60). When the time is up, Cove goes to the home screen and shows a full-screen cover: "Instagram is done for today", with the title of the next action card (hidden while the app lock is on). Opening the app again does the same until midnight. There is no "5 more minutes".

- **Which apps**: when limits are first turned on, the installed social and video apps in `KnownTimeSinks` are chosen. Any app with a launcher icon can be added, except Cove, the launcher, the phone app and Settings.
- **Permissions**: Usage access (`PACKAGE_USAGE_STATS`) and Display over other apps (`SYSTEM_ALERT_WINDOW`). Android 15 and later may grey these out for a sideloaded app: App info > ⋮ > Allow restricted settings.
- **How**: `AppLimitService`, a foreground service (type `specialUse`), reads `UsageStatsManager` events once a second while the screen is on and does nothing while it is off. `UsageTracker` adds up the time from midnight. The service starts with the process (so also after a restart or an update) and when the sheet or the app opens; it stops itself when limits are off or a permission is taken away.
- **The cover goes away** by itself for a call, a ringing alarm or any other app that opens, and when the screen goes off.
- **Privacy**: the list, the limit and the usage stay on this phone. Nothing is stored about usage; it is read from Android each time.

Limits of the design: Android has no public API for Digital Wellbeing and no way for a normal app to block another one for good. The user can turn limits off, take a permission away or use the web site in a browser. An app takes about a second to close. Picture-in-picture and a second user or work profile are not counted.

Test in a debug build: `--ei limitSeconds 10` replaces the minutes.
