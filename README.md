# Mybuds

A personal Android app that makes OnePlus Nord Buds 3 react to what the phone is doing,
starting with switching to transparency when audio or video pauses.

## Status

Confirmed on real Nord Buds 3: connecting, battery, pause to transparency (on an earlier version), mode on connect after turning
Bluetooth off and on, and every setting below except taking a photo with a double tap. The rest passes
its tests but still needs trying by hand. The redesigned tabs in 0.8 have been checked on the phone with real buds.

Automations:

- **Pause to transparency:** switches when media pauses and goes back when it resumes
- **Choose apps:** ignore pauses from the apps you pick
- **Calls:** transparency during calls, then back
- **Mode on connect:** start in ANC, off or transparency whenever the buds connect
- **Safe starting volume:** turns media down to your level, 40% at first, each time the buds connect
- **Speaker guard:** turns media on the phone's speaker to zero when the buds disconnect
- **Sound for each app:** its own equaliser when an app starts playing
- **Low battery warning:** at 10, 20 or 30%, or when about 30 minutes are left
- **Time left:** always on the Buds tab. It starts from OnePlus's figures, then learns from how fast your own buds drain
- **Wake me at my stop:** follows a trip to a saved bus or train stop, and speaks, vibrates and switches to transparency at the distance you set
- **Room Listener:** plays what the phone's microphone hears into the buds, also with the screen off. Three taps on a bud can start and stop it
- **Home screen widget:** the battery of each bud, the time left, and buttons for ANC, off and transparency
- **Quick settings tiles:** pause to transparency, noise mode, and Room Listener

Settings kept on the buds, the ones HeyMelody offers for this model:

- **Noise mode:** ANC, off or transparency
- **Sound:** Balanced, Serenade or Bass, your own equalisers, BassWave and its strength, game mode
- **Touch controls:** each tap and hold for each bud, the modes that touch and hold goes through, double tap for photos
- **Dual connection:** on or off, and which devices the buds know
- **Find my buds:** a loud sound that stops by itself after 30 seconds

The app has four tabs. [DESIGN.md](DESIGN.md) explains the look and what goes where.

- **Buds:** battery, noise mode, and the tools you start yourself: Room Listener, the stop alert and Find my buds
- **Automations:** what Mybuds does by itself, grouped by when it happens
- **Sound** and **Touch:** settings kept on the buds

The gear on the Buds tab opens **Settings**: dual connection, adding the widget and tiles, and Diagnostics.
Someone new sees three automations to start with on the Buds tab until they tap Done.

**Diagnostics** has the connection, battery, mode test, feature check and a shareable log.

Left out on purpose: firmware updates, because a failed one could ruin the buds. The buds also report settings that
HeyMelody doesn't show for this model, such as spatial audio and hearing enhancement, so those are left alone.

Mybuds and HeyMelody can't both be connected to the buds' controls at once.

## How the automation works

- Android tells the app when any media player starts or stops, and when a call is active. Neither needs a permission.
- Location is only used while a trip to a stop is running. Stops stay on the phone and never go in the log. Android looks up places by name, so the app has no internet permission.
- The microphone is only used while Room Listener is on. Sound goes from memory straight to the buds: nothing is recorded, saved or sent.
- The buds can't send an app a tap of its own. For the Room Listener shortcut, three taps are set to the voice assistant, and Mybuds answers that request in its place.
- Notification access is optional and used only for Choose apps, because Android won't name the playing app without it.
  The app doesn't read notifications.
- The widget and the noise mode tile connect to the buds first if nothing is connected yet. They show a mode only after the buds report it.
- Pauses and calls are separate reasons to be in transparency. The buds go back only when none is left.
- A mode you pick yourself is left alone.
- The mode to go back to is saved, so putting the buds away while paused doesn't lose it.
- A background service holds the connection. It starts when the buds connect and stops when they go away.

## Build

Needs JDK 21 and an Android SDK with platform 37. Set `sdk.dir` in `local.properties`.

    ./gradlew :app:assembleDebug
    ./gradlew :app:testDebugUnitTest

The APK is written to `app/build/outputs/apk/debug/`. The tests also render each screen to `app/build/screens/`.
Requires Android 13 or newer.

## How it talks to the buds

Android has no public way to change earbud modes, so the app uses the buds' own unofficial protocol.
The message format was worked out from public notes on related OnePlus, Oppo and Realme models:

- [Cracking OPOv1](https://aasheesh.vercel.app/blog/oneplus-buds) (Nord Buds 3 Pro)
- [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) (Oppo and Realme)

No code from either project is used.
