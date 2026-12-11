# Untethered Teleprompter (teleprompter_xw)

English | [中文](README.md)

A floating teleprompter for Android, built for voice-over recording: keep your script floating on screen and auto-scrolling while you film with the camera — no need to look away from the lens.

## Changelog

See [CHANGELOG_EN.md](CHANGELOG_EN.md).

## ⚠️ Personal project, not on any app store — overlay permission needs manual unlocking

This app is installed directly via APK (unknown source). Android 13+ blocks the overlay permission for such apps by default, so you need to unlock it once manually:

1. Open Settings → Apps → **Untethered Teleprompter** → tap the **⋮** menu at the top right → **Allow restricted settings**
2. Go back to Settings → Apps → Special app access → **Display over other apps** → Allow

Alternatively, install via adb to avoid the restriction entirely: `adb install -r app-release.apk`

## Download

Grab the latest APK from [Releases](https://github.com/xwde0205/teleprompter_xw/releases) (~8.8MB, minSdk 26 / Android 8.0+).

## Features

- **Floating prompter window**: shows your script above any app — pair it with the system camera or screen recorder to shoot talking-head videos
- **One-tap start**: tap the big center button on the overlay → countdown (0–15 s, adjustable) → auto-scroll, pausing automatically at the end
- **Control while filming**: all controls hide while scrolling; tap the content area to pause and bring up the toolbar — drag the toolbar to move the window
- **Drag-to-resize**: drag the corner handle to resize the window in real time (jank-free), with separate portrait/landscape size memories — position and size are remembered across sessions
- **Floating bubble**: collapse the prompter into a small bubble with one tap and expand it anytime, without blocking the camera view
- **Window rotation**: 0°/90°/180°/270° rotation menu in one tap, or follow the system camera orientation
- **Back to start**: jump back to the beginning of the script and start over
- **Script management**: multiple scripts stored locally in Room; if the title is left blank, the first line of the script is used automatically; scripts scrolled through completely are archived into the "Completed" tab
- **Fine-tuned controls**: font size / line spacing / background opacity / reading-marker position / scroll speed (with live preview) / speech rate / countdown, applied instantly
- **Teleprompter rig support**: horizontal mirror (beam-splitter rigs), centered text alignment, top/bottom edge fade
- **Bluetooth remote · follows camera recording**: when the overlay sits on top of the system camera, the teleprompter starts scrolling the moment a Bluetooth remote starts recording, and pauses automatically when recording ends (enable "Bluetooth Remote · Follow Camera Recording" in the overlay settings)
- **Multilingual**: UI in Chinese and English — follow the system language or switch in-app
- **Light & dark themes**: studio dark / daylight light, switching with the system

## Screenshots

| Home · Script list | Editor | Floating teleprompter |
|:---:|:---:|:---:|
| ![Home](screenshots/home_list.png) | ![Editor](screenshots/editor.png) | ![Overlay](screenshots/overlay.png) |
| **Overlay on camera (scrolling)** | **Floating bubble** | **Overlay settings panel** |
| ![On camera](screenshots/overlay_on_camera.png) | ![Bubble](screenshots/floating_bubble.png) | ![Settings](screenshots/overlay_settings.png) |

## Tech Stack

Kotlin + Jetpack Compose (Material 3) · Room · DataStore · WindowManager overlay (`SYSTEM_ALERT_WINDOW`) · minSdk 26 / targetSdk 37

## Build

```bash
git clone https://github.com/xwde0205/teleprompter_xw.git
cd teleprompter_xw
./gradlew assembleDebug     # debug build
./gradlew assembleRelease   # release build (properly signed; keystore is configured via keystore.properties, not committed)
```

Output goes to `app/build/outputs/apk/`.

## Usage

1. Install the APK and grant the overlay permission on first launch
2. Create a script and paste your voice-over text (title auto-fills from the first line if left blank)
3. Tap "Teleprompt" on the card to open the floating window
4. Switch back to the camera, tap the center button on the overlay, and it starts scrolling after the countdown
5. Mid-take, collapse it into a floating bubble to free up the frame; with "Bluetooth Remote · Follow Camera Recording" enabled, starting/stopping recording with the remote also starts/pauses the teleprompter automatically
6. Scripts scrolled through completely land in the "Completed" tab on the home screen

## License

[MIT License](LICENSE)
