# Dynamic Island for Android (Galaxy A16)

A small, dependency-free Kotlin app that draws an iPhone-style pill at the top of the screen.

## What it does

| Feature | How it works |
|---|---|
| Music / video | Reads the active media session. Shows art, title, artist, equalizer bars. Tap to expand: prev / play-pause / next and a progress bar. Tap the header to open the player. |
| Calls | Picks up the call notification from your phone app and shows its Answer / Decline buttons. |
| Notifications | Shows new, non-silent notifications for a few seconds. Tap to expand, tap again to open the app. Ongoing and silent ones are ignored. |
| Timer | Built-in countdown (1, 5, 10 min). Expand for Cancel / +1 min. Vibrates when finished. |
| Charging | Shows "Charging 45%" when you plug in, and a low-battery warning. |

Gestures: tap = expand, tap header = open source app, swipe up = collapse / dismiss, long-press = dismiss.

## Why it is light on RAM

- No libraries (no AndroidX, no Compose). The island is one custom View that draws with Canvas.
- The overlay window only exists while there is something to show, then it is removed.
- Nothing polls. Everything is driven by system callbacks. Redraws only happen while animating, while the equalizer is visible, or while a progress bar is expanded.
- Release builds are shrunk with R8.

I have not measured the exact RAM figure on a real A16. Check it yourself under Settings > Battery > App usage, or Developer options > Running services.

## Build it

1. Install Android Studio and open this folder (`DynamicIsland`). Let it sync. It downloads Gradle and the Android SDK 34 itself.
2. Turn on USB debugging on the phone (Settings > About phone > Software information > tap Build number 7 times, then Developer options > USB debugging).
3. Plug the phone in and press Run, or build an installable APK with Build > Build APK(s) (use the `release` variant for the smallest one). The release build is signed with the debug key, so it installs directly.

## Set it up on the phone

Open the app and do the three steps in order. The status lines at the top show a tick when each is done.

1. **Display over other apps**: allow it.
2. **Notification access**: switch on "Dynamic Island". If it is greyed out ("Restricted setting"): App info > three dots top right > Allow restricted settings, then try again.
3. **Battery**: App info > Battery > Unrestricted. Also turn off Settings > Battery > Background usage limits > "Put unused apps to sleep" for this app, otherwise One UI may stop it.

Then press **Show test island**. Use the slider to move the pill up or down so it lines up with your front camera.

## Known limits

- It cannot appear on the lock screen or over some full-screen apps. Android does not allow third-party overlays there.
- It is an overlay, not a real hardware island, so the pill sits on top of the status bar. Samsung's own status icons may peek out on either side.
- Call buttons only exist if the Samsung Phone app puts Answer / Decline actions in its notification. If your call shows without buttons, tap the island to open the call screen instead.
- Notification quick-reply is not supported (needs extra handling for inline replies).
- If the phone is deep asleep when a timer ends, the "Time's up" alert can arrive a moment late, once the phone wakes.
- Written against Android SDK 34 and not compiled or run on a device by me, so expect to fix a small compile error or two on first build.
