# Dynamic Island 4.0 for Android (Galaxy A16)

A dependency-free Kotlin app that draws a Dynamic Island, or a notch, at the top of the screen and turns it into a small command centre. Package `com.example.dynamicisland`, `versionName 4.0`, `versionCode 4`, minSdk 26, target/compile SDK 34, AGP 8.5.2, Kotlin 1.9.24, Java 17. No third-party libraries (JUnit is used only by `gradle test`).

> **Build status: not compiled on a phone or in Android Studio by me.** The sandbox had no Android SDK. What I could verify: every file has balanced brackets, and `Parse.kt` plus its 15 unit tests were compiled with a real Kotlin compiler and all tests pass. Everything else was reviewed by reading. Expect to fix a compile error or two on the first `gradle assembleRelease`, and tell me the exact message.

## How to add this to your repository

1. Copy the whole `app/src` folder over your repo's `app/src` (it adds files and replaces the older ones).
2. Replace `app/build.gradle.kts` (only changes: `versionCode = 4`, `versionName = "4.0"`, and a `testImplementation` line for JUnit).
3. Leave `settings.gradle.kts`, the root `build.gradle.kts`, `gradle.properties`, the Gradle wrapper and `.github/workflows` alone. They are not touched.
4. Build with `gradle assembleRelease --no-daemon`. The APK is in `app/build/outputs/apk/release/`.
5. Optional: `gradle test` runs `ParseTest`.

New source files: `Parse`, `TimerManager`, `BatteryMonitor`, `WeatherManager`, `FocusManager`, `ClipboardModule`, `EdgeLighting`, `AppLauncher`, `ActionReceiver`, `VoiceActivity`, `ModulesPage`, plus the unit test. Rewritten: `IslandService`, `IslandView`, `Model`, `Prefs`, `Demo`, `MainActivity`. Small edits: `Icons`, `Ui`, `AppsPage`, `AndroidManifest.xml`.

## What is in 4.0

**Smart priority manager** (`IslandService`): call > urgent alert or notification > screen recording > timers and stopwatch > navigation and live activities > focus > music > idle pill. The top one is the main pill, the second shows as a split bubble, and you can swipe between all of them. Notifications in the queue are sorted by Android's own importance.

| Module | What it does | Needs |
|---|---|---|
| Music | Artwork (also a soft background), title, artist, animated waveform, position and duration, progress, prev / play-pause / next (only the controls the player supports) | Notification access |
| Timers | Several countdowns with labels, pause / resume / +1 min / cancel, stopwatch with laps, sound and vibration options. Saved, so they survive a restart. End alarm is a battery-friendly Android alarm | Nothing extra |
| Calls | Incoming and ongoing call with live duration, contact name and photo when the dialler puts them in its notification, Answer / Decline using the notification's own buttons | Notification access |
| Charging | Percent, source (AC / USB / wireless), temperature, Android's own time-to-full when it is reliable, full-charge and low-battery alerts, four charging colour styles | Nothing extra |
| Weather | Temperature, conditions, humidity, wind, 3-day forecast, rain alerts, rain animation | **User configures** place and turns it on. Open-Meteo, no key. Internet |
| Navigation | Next instruction, distance, arrival time, progress when present, app icon | Notification access |
| Clipboard | Copied-text preview, copy again, history with a limit you choose, clear | You turn it on |
| Screen recording | Indicator with running time from the recorder's visible notification | Notification access |
| Payments / NFC | M-Pesa and wallet notifications, amount, status, NFC on/off indicator | Notification access |
| Launcher | Favourite apps with categories and order, recent apps | Nothing extra |
| Gestures | Single tap, double tap, long press, swipe left / right / up / down, each set to an action. Move-island drag. Sensitivity slider | Swipe-down panel and screenshot need the accessibility option |
| Themes | iPhone, Graphite, Midnight, Aurora, Sunset, Forest, Berry, Light, Transparent, Glass, Gradient, Neon, AMOLED, Material, and a custom theme | |
| Animations | Spring, Smooth, Fade, Elastic, speed, arrival pop, music waveform, charging and recording pulse. Respects Android's "remove animations" | |
| Focus mode | Four profiles, length, daily schedule, allowed apps, countdown, completion | Nothing extra |
| Voice | Mic button opens Android's speech window. Timer, open app, battery, weather, stopwatch, focus, notes, reminders | A speech service on the phone |
| Edge lighting | Glowing frame for notifications and charging, pulse or sweep, colour, duration, speed | Overlay access |

Everything from v3 stays: always-visible idle pill, island and notch shapes, split bubble, per-app block list, hide-in-apps, quiet hours, volume HUD, history, backup and restore.

## Permissions, and why

- **Notification access** (required): reads notifications, calls, payments and media sessions. Stays on the phone.
- **Accessibility service "Show above everything"** (optional): draws the island above the status bar, tells which app is in front for "Hide island in apps", and runs the screenshot and notification-panel actions. `canRetrieveWindowContent` is false: it cannot read your screen or typing. A disclosure dialog explains this before the settings open.
- **Display over other apps** (fallback if you skip accessibility): draws the island and edge lighting.
- **SYSTEM_ALERT_WINDOW, VIBRATE**: for the overlay and timer buzz.
- **INTERNET**: used only by the optional weather module. If you never turn weather on, no network request is made.
- **`<queries>` entry** for launcher apps replaces the broad `QUERY_ALL_PACKAGES` permission that v3 had.
- **No** microphone, contacts, phone-state, location, camera, storage or exact-alarm permissions.

## Requires external configuration

Only weather: enter a place name, latitude and longitude in Modules > Weather and turn it on. The provider is Open-Meteo (free, no key, non-commercial terms apply). No key is stored in the source.

## Android platform limits (not bugs)

- **Clipboard**: since Android 10 an app is only told about copies while it is in front. Use "Capture clipboard now" in Modules, or the island shows copies made while this app is open.
- **Calls**: Answer and Decline work only if the dialler's notification offers those buttons. There is no way around that and the app does not try. Contact name and photo come only from that notification.
- **Screen recording**: detected from the system or Samsung recorder's visible notification. The island cannot start, stop or hide a recording.
- **Navigation**: parsed from the navigation app's notification. It is not a direct Google Maps integration, and apps word these notifications differently.
- **Payments**: the status says "Confirmed" only when the notification text says so. Anything that looks like a PIN or one-time code is never shown. The app cannot start payments or read accounts.
- **Voice**: Android's own recogniser does the listening. The app asks it to prefer offline, but the phone's speech service decides whether audio is processed on-device.
- **Timers**: alarms are inexact (exact alarms need a special permission), so in deep sleep the end alert can come a minute or two late. While the phone is awake it is on time.
- **Lock screen**: whether overlays show there depends on Android and the device. Not promised.
- **Drag-and-drop ordering** of favourites is done with up / down buttons. **Recently used apps** means apps opened from the island or seen in front by the accessibility helper; real usage history needs a special "usage access" permission I did not add.
- Samsung may hold the app back. Set Battery to Unrestricted, and use Allow restricted settings if accessibility is greyed out.

## First-time setup on the phone

1. Install, open, follow the welcome guide.
2. Allow notification access.
3. Turn on the accessibility option (recommended), or allow Display over other apps.
4. Battery > Unrestricted.

## Before publishing to Google Play

Change `applicationId`, sign with your own key, add a privacy policy URL, and complete the Accessibility API declaration and the notification-access forms. The privacy text in the app (More > Privacy) is a starting point.

## Known issues / not done

- Not built or run on a device (see top).
- Edge lighting and weather rain use simple canvas drawing, not photo-quality effects.
- No Room or DataStore: settings use `SharedPreferences`, timers are saved as a small JSON string, history is in memory.
- The module classes are plain Kotlin objects wired through `IslandService`, not a larger rewrite of the existing architecture.


## Update 4.0b: layout fixes, new navigation, remaining features

**Opened island layout.** Nothing is cut off any more. The "Opened height" slider used to scale the whole card while the
content kept its size. Now the content is measured first: below 100 % the spacing tightens, above 100 % the extra room is
shared top and bottom. Message text wraps to three lines, buttons share the row, show an icon plus label when there is room,
shrink long labels before cutting them, and highlight while pressed. The opened card has a soft glow in the activity's
colour and a hairline edge.

**New app navigation.** Four tabs: Home, Style, Modules, Settings. Settings is a list of 15 sections (General, Island
appearance, Notifications, Music, Battery, Timers, Gestures, Themes, Animations, Focus mode, Voice assistant, Edge lighting,
Privacy, Permissions, Performance) plus Quick tools, Backup and About. Home has a status card, quick access tiles and a
feature overview. App appearance (system, light, dark) and an accent colour are in Settings > General.

**Added.**
- Wave animation style (Settings > Animations).
- Spoken replies to voice commands (Settings > Voice assistant). Uses Android text-to-speech, off by default.
- Contact names and photos on calls (Settings > Privacy). Optional. Asks for the Contacts permission only when you turn it on.
- NFC on/off alerts (Modules > Payments and NFC). Android has no general "NFC is being used" signal, so this shows when NFC is switched on or off.
- Group notifications by app (Settings > Notifications). Press and hold an item in Recent notifications to mute that app.
- Music: artwork background and waveform switches.

**New permission.** `READ_CONTACTS`, runtime and optional. Nothing else changed.

**Files changed or added since the first v4 zip:** `IslandView.kt`, `IslandService.kt`, `MainActivity.kt`, `ModulesPage.kt`, `Prefs.kt`,
`Ui.kt`, `AndroidManifest.xml`, `README.md`, and new `Speaker.kt` and `Contacts.kt`.

Still not compiled or run on a phone by the author. Send any build error and it will be fixed.
