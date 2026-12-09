# Untethered Teleprompter (teleprompter_xw)

English | [中文](README.md)

A floating teleprompter for Android, built for voice-over recording: keep your script floating on screen and auto-scrolling while you film with the camera — no need to look away from the lens.

## ⚠️ Personal project, not on any app store — overlay permission needs manual unlocking

This app is installed directly via APK (unknown source). Android 13+ blocks the overlay permission for such apps by default, so you need to unlock it once manually:

1. Open Settings → Apps → **Untethered Teleprompter** → tap the **⋮** menu at the top right → **Allow restricted settings**
2. Go back to Settings → Apps → Special app access → **Display over other apps** → Allow

Alternatively, install via adb to avoid the restriction entirely: `adb install -r app-release.apk`

## Download

Grab the latest APK from [Releases](https://github.com/xwde0205/teleprompter_xw/releases) (~8.8MB, minSdk 26 / Android 8.0+).

## Features

- **Floating prompter window**: shows your script above any app — pair it with the system camera or screen recorder to shoot talking-head videos
- **One-tap start**: tap the big center button on the overlay → 3-second countdown → auto-scroll, pausing automatically at the end
- **Control while filming**: all controls hide while scrolling; tap the content area to pause and bring up the toolbar — drag the toolbar to move the window, drag the corner handle to resize it
- **Window rotation**: rotate the overlay orientation (portrait shooting included), or let it follow the system camera orientation
- **Script management**: multiple scripts stored locally in Room; if the title is left blank, the first line of the script is used automatically
- **Fine-tuned controls**: font size / line spacing / background opacity / reading marker position / default scroll speed (0–2×, 0.05 step), applied instantly
- **Multilingual**: UI in Chinese and English — follow the system language or switch in-app
- **Light & dark themes**: studio dark / daylight light, switching with the system
- **Touch passthrough**: let touches pass through the prompter window while filming so the underlying app stays fully usable

## Tech Stack

Kotlin + Jetpack Compose (Material 3) · Room · DataStore · WindowManager overlay (`SYSTEM_ALERT_WINDOW`) · minSdk 26 / targetSdk 37

## Build

```bash
git clone https://github.com/xwde0205/teleprompter_xw.git
cd teleprompter_xw
./gradlew assembleDebug     # debug build
./gradlew assembleRelease   # release build (debug-signed for now, installable directly)
```

Output goes to `app/build/outputs/apk/`.

## Usage

1. Install the APK and grant the overlay permission on first launch
2. Create a script and paste your voice-over text (title auto-fills from the first line if left blank)
3. Tap "Teleprompt" on the card to open the floating window
4. Switch back to the camera, tap the center button on the overlay, and it starts scrolling after the countdown

## License

[MIT License](LICENSE)
