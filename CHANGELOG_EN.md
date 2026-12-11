# Changelog

English | [中文](CHANGELOG.md)

## v1.2 (in development)

### Added

- **Clipboard quick import**: copy a script in WeChat, switch back to the app and a bottom import sheet pops up automatically (title from the first line, content preview, duplicate content won't be imported twice), with "Import" and "Import & Edit" actions
- **Undo delete**: after deleting a script a snackbar with "Undo" appears; tapping it restores the script as it was (id, timestamps and completion mark included)
- **Editor autosave**: drafts are saved silently 1.5 s after typing stops — crashes or accidental exits no longer lose your script; empty drafts are not stored
- **Manual completion marking**: long-press a script item and confirm to mark it as completed (moves to the "Completed" tab); long-press a completed item to remove the mark
- The "Completed" tab is sorted by completion time (newest first), and cards show the completion time (the default tab still shows the edit time)
- The "Completed" tab supports switching the sort order: completion time / created time / last edited (both newest first)
- The "Scripts" tab supports switching the sort order: created time / last edited (newest first); for brand-new scripts the created and edited times are identical

### Changed

- Editing a script's content now clears its completion mark automatically (title-only changes are unaffected)

### Fixed

- After creating a new script, returning to the list required scrolling up manually to find it: the list now auto-scrolls to the top when a new entry is inserted
- The system back button in the editor exited the app instead of returning to the list: a BackHandler now returns to the list

## v1.1 (2026-12-10)

### Added

- **Drag-to-resize overlay**: drag the corner handle to resize the floating window in real time (only the inner layout updates during the drag — zero WMS transactions, no jank); size is saved on release, with separate memories for portrait and landscape
- **Window position memory**: reopening the prompter restores its last position and size
- **Floating bubble**: collapse the prompter into a small bubble with one tap; tap the bubble to bring it back without blocking the camera view
- **Horizontal mirror**: for use with a beam-splitter teleprompter rig
- **Centered text alignment**: switch the script between centered and left-aligned
- **Top/bottom edge fade**: gradient fade at the top and bottom edges to keep your eyes on the current reading line
- **Bluetooth remote / volume-key control**: control playback with a Bluetooth shutter remote or headset volume keys (volume up = play/pause, volume down = back to start, implemented via MediaSession)
- **Live speed preview**: a preview strip pops up while adjusting the scroll-speed slider and auto-hides after 3 seconds
- **"Completed" tab on the home screen**: scripts scrolled through completely in the prompter are marked automatically and archived there
- **"Back to start" button**: jump back to the beginning of the script and start over
- **Rotation menu**: 0° / 90° / 180° / 270° / follow the system camera orientation, one tap each
- Start countdown range extended to 0–15 seconds

### Changed

- The overlay settings panel is rebuilt into two tabs ("Display" / "Controls"), sharing a single implementation (`OverlaySettingsContentView`) with the in-app settings screen so both sides stay in sync instantly
- Frame callbacks are no longer posted while idle (`Choreographer` is attached on demand) — near-zero power drain while paused or collapsed

### Removed

- Touch passthrough (the old "Passthrough" button position is now "Back to start")

### Fixed

- The scroll-speed slider in settings had no effect on the running prompter window (config changes were not propagated to the overlay)

## v1.0 (2026-12-09)

- Initial release: floating prompter window, one-tap start (3-second countdown auto-scroll), draggable window, whole-window rotation, Room-based script management, fine-tuned font size / line spacing / background opacity / reading-marker position, Chinese & English UI, light & dark themes
