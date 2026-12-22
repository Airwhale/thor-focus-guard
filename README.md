# Thor Focus Guard

An Android accessibility service for the **AYN Thor** dual-screen handheld that keeps the controller on the top screen while you play.

## The problem

On Android, the controller follows whichever screen you touched last. On the Thor, brushing the bottom screen mid-game moves the controller there, and your character stops responding until you touch the top screen again.

## What it does

- While a game or emulator is in front on the top screen, it lays an invisible layer over the bottom screen. Touches there no longer steal the controller.
- Touching the bottom screen shows a short hint: *"Controller locked to the top screen while you play. Hold here for 2 seconds to use this screen."*
- Holding the bottom screen for 2 seconds lifts the layer until you start a different game.
- Emulators whose games use the bottom screen (Azahar for 3DS, melonDS for DS, Cemu for Wii U) are never covered.
- Front ends and launchers (ES-DE, ES-DE Companion, Pegasus, Cocoon and others) are not treated as games.

### A game on the bottom screen, a video on the top

Since 3.4 it works the other way round too: while a game runs on the bottom screen and a video app (YouTube, Netflix, Chrome and others) is on the top one, the layer covers the top screen, so a stray touch does not pause the video or take the controller. Hold that screen for 2 seconds to use it. The [Watch and Play](https://github.com/Airwhale/thor-watch-and-play) app sets up either arrangement.

### Optional: bottom-screen burn-in sweep

Off by default. Turn it on in Settings > Accessibility > Thor Focus Guard > Settings. Every 2, 5, 10 or 15 minutes (your choice) a band of white noise runs down the bottom screen for 5 seconds, so a dock or menu bar that never moves does not burn into the OLED. The Thor's own pixel refresher only runs after the whole screen has been still, so a moving picture keeps postponing it; the sweep does not wait for that. It is skipped while a DS, 3DS or Wii U game uses the bottom screen, while a video app is on it, and while the bottom screen is off. The band is drawn on a layer that ignores touches.

From a PC: `adb shell am broadcast -a local.thor.focusguard.SET_SWEEP --ez enabled true --ei minutes 5` changes the setting, and `adb shell am broadcast -a local.thor.focusguard.SWEEP` runs one sweep now.

A game is anything Android marks as a game (`CATEGORY_GAME` or `FLAG_IS_GAME`), plus a list of emulators and ports that don't mark themselves. The lists are at the top of [`FocusGuardService.java`](src/local/thor/focusguard/FocusGuardService.java).

### How it works

Android only moves key focus to a touched window if that window can take focus. The layer is a `TYPE_ACCESSIBILITY_OVERLAY` window with `FLAG_NOT_FOCUSABLE`, created through a window context for the bottom display. It swallows the touch without taking focus. No root and no special settings are needed.

### Why not AYN's own Focus Mode

The Thor's own "Focus Mode" setting (`screen_focus_lock`) can lock focus too. Switching it automatically around a game launch left RetroArch ignoring the controller, so this service never touches that setting.

## Install

1. Download `FocusGuard.apk` from [Releases](../../releases) and install it, or run `adb install FocusGuard.apk`.
2. Open Settings > Accessibility > Thor Focus Guard and turn it on.
3. Optional: in the same place, open Settings to turn on the burn-in sweep.

To stop it, turn it off in the same place.

## Build

`build.sh` builds and signs the APK without Gradle, using only the Android SDK command-line tools (aapt2, javac, d8, zipalign, apksigner). It expects a portable JDK 17 and SDK under `C:\game\tools\android-build`; change the `T=` line to point at yours. A signing key is created on the first build and is never committed.

Target SDK 33, minimum SDK 26.

## Licence

MIT
