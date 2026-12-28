# Thor Focus Guard

An Android accessibility service for the **AYN Thor** dual-screen handheld that keeps the controller on the top screen while you play.

## The problem

On Android, the controller follows whichever screen you touched last. On the Thor, brushing the bottom screen mid-game moves the controller there, and your character stops responding until you touch the top screen again.

## What it does

- While a game or emulator is in front on the top screen and the bottom screen shows a menu, a launcher or a video, it lays an invisible layer over the bottom screen. Touches there no longer steal the controller.
- Touching the bottom screen shows a short hint: *"Controller locked to the top screen while you play. Hold here for 2 seconds to use this screen."*
- Holding the bottom screen for 2 seconds lifts the layer until you start a different game.
- Any other app on the bottom screen (a map, a translator, a dual-screen port) is left alone, so you can use it while you play.
- Emulators whose games use the bottom screen (Azahar for 3DS, melonDS for DS, Cemu for Wii U) are never covered.
- Front ends and launchers (ES-DE, ES-DE Companion, Pegasus, Cocoon and others) are not treated as games.

### A game on the bottom screen, a video on the top

Since 3.4 it works the other way round too: while a game runs on the bottom screen and a video app (YouTube, Netflix, Chrome and others) is on the top one, the layer covers the top screen, so a stray touch does not pause the video or take the controller. Hold that screen for 2 seconds to use it.

### Optional: volume for the game and the video

Touching a video while you play shows two sliders, **Game** and **Video**, for 5 seconds. The game keeps the controller. This needs the helper app Thor Screen Volume, which comes with [Thor Watch and Play](https://github.com/Airwhale/thor-watch-and-play): install `ScreenVolume.apk` from [its releases](https://github.com/Airwhale/thor-watch-and-play/releases/latest) and follow [its one setup step](https://github.com/Airwhale/thor-watch-and-play/blob/main/screenvolume/README.md). Without it only the hint is shown.

### Optional: bottom-screen burn-in sweep

Runs a 5-second band of white noise down the bottom screen every 2, 5, 10 or 15 minutes to prevent burn-in. Skipped while a game or video is on that screen.

Off by default. Turn it on in Settings > Accessibility > Thor Focus Guard > Settings.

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
