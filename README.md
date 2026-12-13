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

## What is new in v3

- Redesigned app: grouped cards, icon tiles, theme gallery, bottom navigation and a welcome/setup guide. All icons are drawn in code.
- Faster touch: the island reacts on touch-down, has a larger invisible touch area, and swipes fire as soon as the finger has moved.
- **Show above everything**: an optional accessibility service puts the island in a layer above the status bar and other apps, so it covers what is below it.
- Split bubble: a second activity (e.g. timer plus music) shows as a small bubble. Tap it or swipe sideways to swap.
- Volume and ringer HUD, quiet hours, hide the island in chosen apps, swipe down for the notification panel, screenshot button.
- Notification history (memory only), backup/restore of settings, troubleshoot tools, privacy page.

## Gestures

Tap expands (or opens the app, if chosen). Swipe up closes or dismisses. Swipe down opens the notification panel. Swipe sideways swaps the main activity and the bubble. Press and hold does what you chose in Behavior.

## Build

1. Open the `DynamicIsland` folder in Android Studio and let it sync.
2. Enable USB debugging on the phone and press Run. Or Build > Build APK(s) with the `release` variant (signed with the debug key so it installs directly).

## First-time setup on the phone

The app opens with a setup guide (Home > top row reopens it).

1. Allow notification access. If it is greyed out: App info > three dots > Allow restricted settings.
2. Turn on the accessibility option "Show above everything" (recommended). Without it, allow Display over other apps and the island sits below the status bar.
3. App info > Battery > Unrestricted.

## Before publishing to Google Play

- Change `applicationId` and sign with your own key.
- Add a privacy policy URL, and complete the Accessibility API declaration and the Notification access (sensitive permissions) forms. `QUERY_ALL_PACKAGES` also needs a declaration, or can be replaced with a `<queries>` entry.

## Known limits

- Drawing on the lock screen is up to Android and the device; it may not show there.
- It is an overlay, so Samsung status icons may peek out on either side of it. Use Horizontal offset and size sliders to fit your camera.
- Call and alarm buttons only appear if the app puts them in its notification. If not, tap the island to open the app.
- Inline reply uses a small dialog, because an overlay can't show the keyboard.
- The "Time's up" alert can arrive a moment late if the phone is in deep sleep.
- Written against Android SDK 34 and not compiled on a real device by me, so expect to fix a compile error or small bug on the first build.
