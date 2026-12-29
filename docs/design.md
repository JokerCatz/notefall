# notefall design

An Android app for practising the piano: a song is shown as falling notes or a scrolling staff,
a digital piano can play parts of it over Bluetooth MIDI, and what the player plays on the piano
is judged or recorded. The app makes no sound of its own; without a piano it is a silent preview.

Kotlin and Jetpack Compose, one Gradle module (`app`), landscape, dark. `minSdk 28`.

## Packages

Under `pro.ox1ab.notefall`. Logic that can be pure is kept free of Android and tested on the JVM.

| Package | What it holds |
|---|---|
| `song` | The song model, Standard MIDI File reading and writing, the assignment of tracks to hands. |
| `play` | The playback clock (`Transport`), the list of messages for the parts the piano plays, and the `Session` that sends them on time and follows the keys pressed. |
| `practice` | Judging and the limit for wait mode (`Judge`). |
| `record` | Turning what is played into a song (`Recorder`), and the saved takes (`Takes`). |
| `library` | Reading the song library, search and filters, recents, favourites, remembered hands. |
| `midi` | `MidiLink`, its BLE-MIDI implementation, the choice of device (`scanStep`), the stream parser, and `DemoLink`, a stand-in piano for debug builds. |
| `update` | The check for a newer release on GitHub, the download and the hand-over to the installer: the only use of the network. |
| `ui` | The Compose screens. The falling notes, the staff and the keyboards are drawn on canvases from the same session. |

Debug-only code (an automatic player for the demo link) is in `app/src/debug`, with a stub in
`app/src/release`.

A track is the right hand, the left hand or backing. The hands are inferred from track names,
instruments and register; with a single track they are split at middle C. The user can reassign
them. Percussion (MIDI channel 10) is dropped. Each part is played by the user, by the piano, or
muted. The hand inference and the practice rules are ported from
[sightread](https://github.com/sightread/sightread) (GPLv3); the source files are named where
the code is.

## Devices

Any device whose scan record shows the BLE-MIDI service
`03B80E5A-EDE8-4B33-A751-6CE34EC4C700`. The device that connected last is the *usual device* and
is taken on sight by its address. One that matches only by name is taken 3 s after it was first
heard, if it is then the only one of that name; several are offered in a picker. With no usual
device, a single find is taken after 3 s and several are offered. An absent usual device is never
replaced without asking: the others are offered after 6 s. While the picker is open nothing is
taken by itself and the scan goes on until the user chooses or cancels; otherwise a scan gives up
after 20 s with nothing to offer. A lost link is looked for again, and only the device that
dropped, matched by the same rules, is taken.

## MIDI rules

- Only Note On, Note Off and the sustain pedal (CC64) are sent, all on channel 1. Program changes,
  other controllers and pitch bend from a file are never sent, so the piano keeps its own sound.
- Input is never echoed back to the piano. Keys are accepted on any channel.
- Every stop silences what the app left sounding: pause, seek, loop wrap, a change of who plays
  what, leaving the screen, and a deliberate disconnect (which releases first and closes the
  connection 150 ms later). A pedal is only lifted if the app pressed it.
- Messages are handed over at most 5 ms early, with a timestamp. A release is never due before
  the Note On it releases.

## Timing and judging

- The judging windows are real time, so in song time they are multiplied by the speed.
- **Perfect**: within 50 ms. **Good**: within 300 ms. A note more than 300 ms late is **Missed**.
- A key press that matches no note is **Wrong**. It is counted and never blocks. Only a new press
  counts: a key already held does not satisfy a later note.
- Score: 100 per perfect, 50 per good, -25 per wrong, plus 1 per 100 ms that hit notes are held.
  Accuracy: hits / (hits + missed + wrong).
- Wait mode stops time at each note of the player's until every key of that moment is pressed.
  Nothing is missed. The piano's notes of that moment sound with the player's.
- Playing starts, and each loop restarts, after a silent count-in of one measure (can be turned
  off). A loop covers whole measures.
- Speed: 50% to 150%.

## Library format

The app ships with no songs. It reads a folder in its own external files directory
(`/sdcard/Android/data/pro.ox1ab.notefall/files/library/`), filled by `tools/push-library.sh`:

```
index.json
packs/<id>/manifest.json
packs/<id>/...            song files
```

`index.json`:

```json
{"packs": [{"id": "starter", "title": "Starter", "level": 1, "songCount": 1,
            "manifestUrl": "packs/starter/manifest.json"}]}
```

`manifest.json`:

```json
{"songs": [{"id": "s1", "file": "songs/s1.mid", "title": "Paper Boat", "difficulty": 1.5,
            "difficultyTags": [], "duration": 42, "category": "folk", "series": "",
            "composer": "", "license": ""}]}
```

- A pack needs `id` and `manifestUrl`; a song needs `id` and `file`. Everything else is optional.
- `manifestUrl` is relative to the library folder, `file` to `packs/<id>/`. Neither may lead
  outside.
- `duration` is in seconds. Packs are ordered by `level`.
- `category` values with a translated name: `classical`, `baroque`, `romantic`, `modern`, `etude`,
  `game`, `anime`, `ghibli`, `pop`, `cpop`, `film`, `folk`, `jazz`, `children`, `christmas`,
  `other`. Any other value is shown as written.
- Song files are MIDI format 0 or 1 with ticks-per-quarter timing, at most 8 MiB and 200,000 notes.

Recordings are MIDI files in the app's private storage.
