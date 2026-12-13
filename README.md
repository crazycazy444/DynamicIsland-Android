# Dynamic Island for Android (Galaxy A16)

A dependency-free Kotlin app that draws an iPhone-style Dynamic Island, or a camera-style notch, at the top of the screen. Everything is configured from the app, with a live preview.

## Features

**Two shapes**
- **Island**: a floating pill.
- **Notch**: attached to the top edge with curved ears. Switching resets sizes to that shape's defaults.

**Always visible**: an idle pill that stays on screen even when nothing is happening. It can be empty, or show the clock, battery or date. Tap it for quick actions: flashlight, 5 minute timer, settings.

**Content**
- Music/video: art, title, artist, equalizer, prev / play-pause / next, progress bar.
- Calls and alarms: Answer / Decline, Snooze / Dismiss from the notification's own buttons.
- Notifications: grouped per app with a counter, short queue for the rest, quick Reply from the island, action buttons.
- Timer (presets and custom), stopwatch, charging and low-battery alerts.
- Live activities: navigation, stopwatch, workout, location sharing notifications stay on screen while active.

**Customise (Style tab)**
- 8 themes (Classic, Graphite, Midnight, Aurora, Sunset, Forest, Berry, Light) plus a custom theme with background, gradient and accent colour pickers.
- Idle size, active size, expanded width and height, collapsed roundness, expanded corner radius, notch ear size.
- Distance from top, horizontal offset, opacity, border, text size.
- Animation speed (slow / normal / fast) and style (bouncy / smooth).

**Behavior tab**
- Idle pill on/off and what it shows.
- Turn each content type on or off.
- How long notifications stay, respect Do Not Disturb, hide message content.
- Tap action (expand or open app), long-press action (dismiss or open settings), auto-collapse time, haptics, hide in landscape.

**Apps tab**: allow or block notifications per app, with search.

## Gestures

Tap expands. Tap the header to open the source app. Swipe up collapses, or dismisses. Long-press does what you chose in Behavior.

## Build

1. Open the `DynamicIsland` folder in Android Studio and let it sync.
2. Enable USB debugging on the phone and press Run. Or Build > Build APK(s) with the `release` variant (signed with the debug key so it installs directly).

## First-time setup on the phone

The Home tab shows a tick for each step.

1. Allow display over other apps.
2. Allow notification access. If it is greyed out: App info > three dots > Allow restricted settings.
3. App info > Battery > Unrestricted, and turn off "Put unused apps to sleep" for this app.

Also turn off Samsung's pop-up (heads-up) notifications in Settings > Notifications, otherwise they sit on top of the island.

## Known limits

- Android doesn't let third-party overlays draw on the lock screen.
- It is an overlay, so Samsung status icons may peek out on either side of it. Use Horizontal offset and size sliders to fit your camera.
- Call and alarm buttons only appear if the app puts them in its notification. If not, tap the island to open the app.
- Inline reply uses a small dialog, because an overlay can't show the keyboard.
- The "Time's up" alert can arrive a moment late if the phone is in deep sleep.
- Written against Android SDK 34 and not compiled on a real device by me, so expect to fix a compile error or small bug on the first build.
