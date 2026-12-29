<img src="docs/banner.jpg" width="100%" alt="notefall">

# notefall

English | [繁體中文](README.zh-Hant.md) | [简体中文](README.zh-Hans.md)

An Android app for practising the piano: songs appear as falling notes or a scrolling staff, a digital piano plays along over Bluetooth MIDI, and what you play is judged or recorded. The app itself makes no sound; everything you hear comes from the piano.

## Screenshots

![Falling notes](docs/screenshots/falling.png)

![Scrolling staff](docs/screenshots/sheet.png)

![Practising, with the score line](docs/screenshots/practice.png)

![Free play, recording](docs/screenshots/free-play.png)

![Song library](docs/screenshots/library.png)

## Features

- Falling notes or a scrolling grand staff, switched at any time.
- Right hand, left hand and backing are each set to **You play**, **Piano plays** or **Mute**. The hands are inferred from the file and can be reassigned.
- Wait mode, scoring (perfect, good, missed, wrong), looping whole measures, 50% to 150% speed, count-in, a draggable progress bar.
- Free play: what you play on the piano or the screen rises up the display; record, replay, rename and delete takes.
- A song library with packs, search, categories, length filter, sorting, recents and favourites; or open a single MIDI file.
- Connects to any BLE-MIDI device, remembers the usual one and asks when there is a choice.
- English, Traditional Chinese and Simplified Chinese.

## What you need

- A tablet with Android 9 or later, used in landscape.
- A digital piano with Bluetooth MIDI, or a BLE-MIDI adapter. A piano accepts one Bluetooth connection at a time, so close other apps that use it.

## Build and install

You need JDK 21 (the version used in development) and the Android SDK with platform 36. The Gradle wrapper brings Gradle 9.4.1 (Android Gradle plugin 9.2.1, Kotlin 2.3.21). Point to the SDK with `ANDROID_HOME`, or with `sdk.dir=/path/to/Android/Sdk` in `local.properties`.

```sh
make test   # unit tests and a release compile
make apk    # debug APK, copied to out/notefall-debug.apk
adb install -r out/notefall-debug.apk
```

`make release` builds the minified release APK into `out/`. It is signed with the keystore named in the properties file `$NOTEFALL_SIGNING`, or `~/.config/notefall/signing.properties` (keys `storeFile`, `storePassword`, `keyAlias`, `keyPassword`); without that file the APK is unsigned.

`tools/release.sh VERSION [--dry-run]` publishes a release on GitHub, with its notes from [CHANGELOG.md](CHANGELOG.md).

## Song library

**The app ships with no songs. You supply your own MIDI files.** Single files can be opened from the app. For a library, lay out a folder like this:

```
index.json
packs/<id>/manifest.json
packs/<id>/songs/*.mid
```

```json
{"packs": [{"id": "starter", "title": "Starter", "level": 1, "songCount": 1,
            "manifestUrl": "packs/starter/manifest.json"}]}
```

```json
{"songs": [{"id": "s1", "file": "songs/s1.mid", "title": "Paper Boat", "difficulty": 1.5,
            "duration": 42, "category": "folk", "series": "", "composer": ""}]}
```

A pack needs `id` and `manifestUrl`, a song `id` and `file`; the other fields are optional. `manifestUrl` is relative to the folder, `file` to `packs/<id>/`. `duration` is in seconds. [docs/design.md](docs/design.md) has the details. Copy the folder to a device connected with adb:

```sh
tools/push-library.sh [-s SERIAL] LIBRARY_DIR
```

The app reads it from `/sdcard/Android/data/pro.ox1ab.notefall/files/library/`. Uninstalling the app removes it.

## Status

Tested on an emulator and briefly on one phone with two BLE-MIDI devices (free play: sound and key display work); song playback timing, judging feel and the tablet layout are not yet verified on hardware. The device picker and remembering the usual device were written after that test and only their selection logic has unit tests.

## Not built

- Latency calibration.
- Engraved scores and MusicXML.
- Sound from the app itself.
- A metronome.

## Privacy

The only network request the app makes is the check for a newer version: at most once a day at start, and when you ask, it reads the latest release of this repository from GitHub; an update is downloaded from there only when you tap Update. Turn the automatic check off in Settings and nothing is sent unless you press the button. There are no analytics and no accounts.

## Licence

GPLv3, see [LICENSE](LICENSE).

## Credits

notefall © its contributors; see [NOTICE](NOTICE).

- The hand inference and the judging and wait-mode rules are ported from [sightread](https://github.com/sightread/sightread) (GPLv3, © its authors); the layout of the library folder follows sightread's.
- The icon and banner artwork were generated with an AI image model.
- Libraries: Kotlin and AndroidX / Jetpack Compose (Apache 2.0).
