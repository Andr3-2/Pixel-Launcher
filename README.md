# Pixel Launcher

A two-tone, pixel-style Android home screen: ink on a plain ground, like an old LCD phone.
Built on [Olauncher](https://github.com/tanujnotes/Olauncher) and kept just as light.

Not affiliated with Google or with the launcher of the same name on Pixel phones.

## What it does

**Home**
- An info box with the clock, date and weather (city, today's high and low).
- Recent calls and messages, newest first; tap one to open it.
- Two widgets: today's calendar events and a checklist.
- A music player for whatever is playing, with previous, play/pause and next.
- A 4-column app grid with 2 to 5 rows that never scrolls, and an Other apps button for everything else.

**Edit mode** (hold an empty part of Home)
- Add apps, move them by tapping one and then another, or hold and drag.
- Theme and Done buttons; Back also leaves edit mode.

**Other apps**
- An alphabetical list with a boxed search and a pixel scroll bar.
- Hold an app to uninstall, rename, hide or open its info.
- Hidden apps stay findable through the Hidden button or Theme › Hidden apps.

**Theme**
- 8 two-tone tints: Classic, Paper, Amber, Ice, Terminal, Dark, Backlight and Forest. Picking one also sets the wallpapers.
- Phone colours: the system's Material colours follow the tint (needs a one-time permission, see below).
- 5 pixel fonts: VT323, Pixelify Sans, Silkscreen, DotGothic16 and IBM Plex Mono.
- App icons redrawn as pixel art, with a choice of how fine the pixels are (24 to 64).
- Lock screen art drawn in the tint's ink, still or animated.
- Text size, bold text, and each Home section on or off.

## Animated lock screen

Theme › Animate lock art turns the lock screen art into a live wallpaper. Android only lets you choose a live wallpaper yourself, so the switch opens the system preview: tap **Set wallpaper**, then **Home screen and lock screen**. Home stays the plain tint colour, because the art is only drawn while the phone is locked. It animates only while the lock screen is showing and the screen is on. Turn the switch off to go back to the still pictures.

## Permissions

All are optional; the launcher asks for each one only when you turn on the feature that needs it.

| Feature | Permission |
| --- | --- |
| Calls, messages and the music player | Notification access |
| Calendar widget | Calendar |
| Weather | Approximate location. Forecasts come from [Open-Meteo](https://open-meteo.com), with no account or key. |
| Phone colours | `WRITE_SECURE_SETTINGS`, granted once from a computer, see below |

To grant the phone colours permission, connect the phone with USB debugging on and run:

```sh
adb shell pm grant app.olauncher android.permission.WRITE_SECURE_SETTINGS
```

For a debug build, use `app.olauncher.debug` instead. The launcher keeps a copy of your previous colour setting and puts it back when you turn the option off.

## Building

You need JDK 21 and the Android SDK. Android 7.0 (API 24) or newer is supported.

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # unit tests
```

The debug build installs next to a release build as `app.olauncher.debug`.

## Credits

- [Olauncher](https://github.com/tanujnotes/Olauncher) by [@tanujnotes](https://github.com/tanujnotes), which this launcher is built on.
- Fonts under the SIL Open Font License 1.1: [VT323](https://fonts.google.com/specimen/VT323), [Pixelify Sans](https://fonts.google.com/specimen/Pixelify+Sans), [Silkscreen](https://fonts.google.com/specimen/Silkscreen), [DotGothic16](https://fonts.google.com/specimen/DotGothic16) and [IBM Plex Mono](https://github.com/IBM/plex). Their licences are in [app/src/main/assets/licenses](app/src/main/assets/licenses) and ship inside the app.
- Weather data by [Open-Meteo](https://open-meteo.com) (CC BY 4.0).

## License

[GNU GPLv3](LICENSE), the same as Olauncher.
